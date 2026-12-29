package co.prestalab.loans.service;

import co.prestalab.support.MutableClock;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import co.prestalab.auth.api.StudentLockSnapshot;
import co.prestalab.auth.api.UserDirectoryService;
import co.prestalab.auth.api.UserSummaryView;
import co.prestalab.catalog.api.EquipmentCatalogService;
import co.prestalab.catalog.api.EquipmentSnapshot;
import co.prestalab.catalog.api.EquipmentSummaryView;
import co.prestalab.catalog.api.EquipmentUsageService;
import co.prestalab.loans.domain.ClosureReason;
import co.prestalab.loans.domain.LoanStatus;
import co.prestalab.loans.dto.LoanEligibilityResponse;
import co.prestalab.loans.dto.LoanItemRequest;
import co.prestalab.loans.dto.LoanRequest;
import co.prestalab.loans.dto.LoanResponse;
import co.prestalab.loans.dto.LoanSummaryResponse;
import co.prestalab.loans.domain.ReturnCondition;
import co.prestalab.loans.entity.Loan;
import co.prestalab.loans.entity.LoanItem;
import co.prestalab.loans.entity.LoanItemReturn;
import co.prestalab.loans.entity.LoanStatusHistory;
import co.prestalab.loans.exception.EquipmentUnavailableException;
import co.prestalab.loans.exception.InsufficientUnitsException;
import co.prestalab.loans.exception.LoanLimitReachedException;
import co.prestalab.loans.exception.LoanNotFoundException;
import co.prestalab.loans.exception.OverdueLoanPendingException;
import co.prestalab.loans.mapper.LoanMapperImpl;
import co.prestalab.loans.repository.LoanItemRepository;
import co.prestalab.loans.repository.LoanItemReturnRepository;
import co.prestalab.loans.repository.LoanRepository;
import co.prestalab.loans.repository.LoanStatusHistoryRepository;
import co.prestalab.shared.dto.PageResponse;
import co.prestalab.shared.exception.ErrorCode;
import co.prestalab.shared.exception.FieldErrorDetail;
import co.prestalab.shared.exception.UnauthorizedException;
import co.prestalab.shared.exception.ValidationException;
import co.prestalab.shared.mapper.TimeMapper;
import co.prestalab.shared.security.AuthenticatedUser;
import co.prestalab.shared.security.Role;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.test.util.ReflectionTestUtils;

/** HU-04: reglas de la solicitud, orden de las validaciones, consultas y titularidad. Hoy es el 10 de noviembre, 09:00. */
@ExtendWith(MockitoExtension.class)
class LoanServiceTest {

    private static final ZoneId BOGOTA = ZoneId.of("America/Bogota");
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-11-10T14:00:00Z"), BOGOTA);
    private static final LocalDate TODAY = LocalDate.of(2026, 11, 10);
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 11, 10, 9, 0);
    private static final long STUDENT = 15L;
    private static final long STAFF = 3L;

    @Mock
    private LoanRepository loans;
    @Mock
    private LoanItemRepository loanItems;
    @Mock
    private LoanItemReturnRepository itemReturns;
    @Mock
    private LoanStatusHistoryRepository history;
    @Mock
    private LoanTransitionService transitions;
    @Mock
    private UserDirectoryService users;
    @Mock
    private EquipmentCatalogService catalog;
    @Mock
    private EquipmentUsageService usage;

    private LoanService service;

    @BeforeEach
    void setUp() {
        service = new LoanService(loans, loanItems, itemReturns, history, transitions, users, catalog, usage,
                new LoanMapperImpl(new TimeMapper(BOGOTA)), CLOCK);
    }

    // ---------------------------------------------------------------- ayudas

    private static LoanRequest request(LocalDate start, LocalDate end, LoanItemRequest... items) {
        return new LoanRequest(start, end, List.of(items));
    }

    private static LoanItemRequest item(long equipmentId, int quantity) {
        return new LoanItemRequest(equipmentId, quantity);
    }

    private static EquipmentSnapshot equipment(long id, int units, boolean requestable) {
        return new EquipmentSnapshot(id, "EQ-" + id, "Equipo " + id, units, requestable);
    }

    private void activeStudent() {
        when(users.lockStudentForUpdate(STUDENT)).thenReturn(new StudentLockSnapshot(STUDENT, "Ana Pérez", true));
    }

    private void withinLimits() {
        activeStudent();
        when(loans.countInProgress(STUDENT, TODAY, NOW)).thenReturn(2L);
        when(loans.countOverdueUnreturned(STUDENT, TODAY)).thenReturn(0L);
    }

    private static Loan stored(long id, long studentId, LoanStatus status, LocalDate start, LocalDate end) {
        Loan loan = Loan.request(studentId, start, end);
        ReflectionTestUtils.setField(loan, "id", id);
        ReflectionTestUtils.setField(loan, "status", status);
        ReflectionTestUtils.setField(loan, "createdAt", NOW.minusDays(1));
        return loan;
    }

    private static LoanItem storedItem(Loan loan, long equipmentId, int quantity) {
        LoanItem item = LoanItem.of(loan, equipmentId, quantity);
        ReflectionTestUtils.setField(item, "loanId", loan.getId());
        return item;
    }

    private void persistOnSave() {
        when(loans.save(any(Loan.class))).thenAnswer(call -> {
            Loan loan = call.getArgument(0);
            ReflectionTestUtils.setField(loan, "id", 154L);
            ReflectionTestUtils.setField(loan, "createdAt", NOW);
            return loan;
        });
        when(loanItems.saveAll(anyCollection())).thenAnswer(call -> call.getArgument(0));
        when(transitions.recordCreation(any(Loan.class), eq(STUDENT), eq(NOW))).thenAnswer(call ->
                LoanStatusHistory.record(call.getArgument(0), null, LoanStatus.SOLICITADO, STUDENT, NOW));
    }

    // ---------------------------------------------------------------- create: camino feliz

    @Test
    void createsTheLoanInSolicitadoWithItsItemsAndTheFirstHistoryRow() {
        withinLimits();
        persistOnSave();
        when(catalog.lockForShare(anyCollection())).thenReturn(List.of(equipment(12, 3, true)));
        when(usage.retainedUnits(anyCollection(), eq(TODAY.plusDays(2)), eq(TODAY.plusDays(4))))
                .thenReturn(Map.of(12L, 1));

        LoanResponse response = service.create(request(TODAY.plusDays(2), TODAY.plusDays(4), item(12, 2)), STUDENT);

        assertThat(response.id()).isEqualTo(154L);
        assertThat(response.status()).isEqualTo(LoanStatus.SOLICITADO);
        assertThat(response.requester()).isEqualTo("Ana Pérez");
        assertThat(response.startDate()).isEqualTo(TODAY.plusDays(2));
        assertThat(response.items()).singleElement().satisfies(line -> {
            assertThat(line.equipmentId()).isEqualTo(12L);
            assertThat(line.name()).isEqualTo("Equipo 12");
            assertThat(line.inventoryCode()).isEqualTo("EQ-12");
            assertThat(line.quantity()).isEqualTo(2);
        });
        assertThat(response.pickupDeadline()).isNull();
        assertThat(response.closureNote()).isNull();
        assertThat(response.createdAt()).hasToString("2026-11-10T09:00-05:00");
        assertThat(response.statusHistory()).singleElement().satisfies(entry -> {
            assertThat(entry.fromStatus()).isNull();
            assertThat(entry.toStatus()).isEqualTo(LoanStatus.SOLICITADO);
            assertThat(entry.changedBy()).isEqualTo("Ana Pérez");
        });

        ArgumentCaptor<Loan> saved = ArgumentCaptor.forClass(Loan.class);
        verify(loans).save(saved.capture());
        assertThat(saved.getValue().getStudentId()).isEqualTo(STUDENT);
        assertThat(saved.getValue().getStatus()).isEqualTo(LoanStatus.SOLICITADO);
        verify(transitions).recordCreation(any(Loan.class), eq(STUDENT), eq(NOW));
    }

    @Test
    void takesTheLocksInTheDocumentedOrderStudentThenEquipment() {
        withinLimits();
        persistOnSave();
        when(catalog.lockForShare(anyCollection())).thenReturn(List.of(equipment(5, 3, true), equipment(9, 3, true)));
        when(usage.retainedUnits(anyCollection(), any(), any())).thenReturn(Map.of());

        service.create(request(TODAY, TODAY, item(9, 1), item(5, 1)), STUDENT);

        InOrder order = inOrder(users, loans, catalog, usage, transitions);
        order.verify(users).lockStudentForUpdate(STUDENT);
        order.verify(loans).countInProgress(STUDENT, TODAY, NOW);
        order.verify(catalog).lockForShare(anyCollection());
        order.verify(usage).retainedUnits(anyCollection(), eq(TODAY), eq(TODAY));
        order.verify(loans).save(any(Loan.class));
        order.verify(transitions).recordCreation(any(Loan.class), eq(STUDENT), eq(NOW));
    }

    @SuppressWarnings("unchecked")
    @Test
    void locksTheEquipmentOfTheRequestWithoutDuplicates() {
        withinLimits();
        persistOnSave();
        when(catalog.lockForShare(anyCollection())).thenReturn(List.of(equipment(5, 3, true), equipment(9, 3, true)));
        when(usage.retainedUnits(anyCollection(), any(), any())).thenReturn(Map.of());

        service.create(request(TODAY, TODAY, item(9, 1), item(5, 1)), STUDENT);

        ArgumentCaptor<java.util.Collection<Long>> ids = ArgumentCaptor.forClass(java.util.Collection.class);
        verify(catalog).lockForShare(ids.capture());
        assertThat(ids.getValue()).containsExactly(5L, 9L);
    }

    @Test
    void aSevenDayRangeStartingTodayAndTheLastAvailableUnitAreAccepted() {
        withinLimits();
        persistOnSave();
        when(catalog.lockForShare(anyCollection())).thenReturn(List.of(equipment(12, 3, true)));
        when(usage.retainedUnits(anyCollection(), eq(TODAY), eq(TODAY.plusDays(6)))).thenReturn(Map.of(12L, 2));

        LoanResponse response = service.create(request(TODAY, TODAY.plusDays(6), item(12, 1)), STUDENT);

        assertThat(response.status()).isEqualTo(LoanStatus.SOLICITADO);
    }

    @Test
    void theThirdLoanInProgressIsAllowed() {
        activeStudent();
        persistOnSave();
        when(loans.countInProgress(STUDENT, TODAY, NOW)).thenReturn(2L);
        when(loans.countOverdueUnreturned(STUDENT, TODAY)).thenReturn(0L);
        when(catalog.lockForShare(anyCollection())).thenReturn(List.of(equipment(12, 3, true)));
        when(usage.retainedUnits(anyCollection(), any(), any())).thenReturn(Map.of());

        assertThat(service.create(request(TODAY, TODAY, item(12, 1)), STUDENT).id()).isEqualTo(154L);
    }

    // ---------------------------------------------------------------- create: errores

    @Test
    void rejectsADuplicatedEquipmentBeforeLockingAnything() {
        assertThatThrownBy(() -> service.create(request(TODAY, TODAY, item(12, 1), item(7, 1), item(12, 2)), STUDENT))
                .isInstanceOfSatisfying(ValidationException.class, ex -> assertThat(ex.getProperties().get("errors"))
                        .isEqualTo(List.of(new FieldErrorDetail("items[2].equipmentId",
                                "Cada equipo solo puede aparecer una vez"))));

        verifyNoInteractions(users, catalog, usage, transitions);
        verify(loans, never()).save(any());
    }

    @Test
    void rejectsAStartBeforeTodayAsADefenseInDepth() {
        activeStudent();
        assertThatThrownBy(() -> service.create(request(TODAY.minusDays(1), TODAY, item(12, 1)), STUDENT))
                .isInstanceOfSatisfying(ValidationException.class, ex -> assertThat(ex.getProperties().get("errors"))
                        .isEqualTo(List.of(new FieldErrorDetail("startDate",
                                "La fecha de inicio no puede ser anterior a hoy"))));

        verifyNoInteractions(catalog, transitions);
    }

    @Test
    void anAccountDeactivatedWhileWaitingForTheLockGetsSessionInvalidatedAndNothingIsCreated() {
        when(users.lockStudentForUpdate(STUDENT)).thenReturn(new StudentLockSnapshot(STUDENT, null, false));

        assertThatThrownBy(() -> service.create(request(TODAY, TODAY, item(12, 1)), STUDENT))
                .isInstanceOfSatisfying(UnauthorizedException.class,
                        ex -> assertThat(ex.getCode()).isEqualTo(ErrorCode.SESSION_INVALIDATED));

        verifyNoInteractions(catalog, usage, transitions);
        verify(loans, never()).save(any());
    }

    @Test
    void theFourthLoanInProgressIsRejectedWithTheLimitMessage() {
        activeStudent();
        when(loans.countInProgress(STUDENT, TODAY, NOW)).thenReturn(3L);

        assertThatThrownBy(() -> service.create(request(TODAY, TODAY, item(12, 1)), STUDENT))
                .isInstanceOf(LoanLimitReachedException.class).hasMessage("Ya tienes 3 préstamos en curso");

        verifyNoInteractions(catalog, usage, transitions);
        verify(loans, never()).save(any());
    }

    @Test
    void aStudentWithAnOverdueLoanCannotRequest() {
        activeStudent();
        when(loans.countInProgress(STUDENT, TODAY, NOW)).thenReturn(1L);
        when(loans.countOverdueUnreturned(STUDENT, TODAY)).thenReturn(1L);

        assertThatThrownBy(() -> service.create(request(TODAY, TODAY, item(12, 1)), STUDENT))
                .isInstanceOf(OverdueLoanPendingException.class)
                .hasMessage("Tienes un préstamo vencido pendiente de devolución");

        verifyNoInteractions(catalog, usage, transitions);
        verify(loans, never()).save(any());
    }

    @Test
    void theLimitIsCheckedBeforeTheOverdueBlock() {
        activeStudent();
        when(loans.countInProgress(STUDENT, TODAY, NOW)).thenReturn(3L);

        assertThatThrownBy(() -> service.create(request(TODAY, TODAY, item(12, 1)), STUDENT))
                .isInstanceOf(LoanLimitReachedException.class);

        verify(loans, never()).countOverdueUnreturned(any(), any());
    }

    @Test
    void anEquipmentInMaintenanceIsUnavailable() {
        withinLimits();
        when(catalog.lockForShare(anyCollection())).thenReturn(List.of(equipment(12, 3, false)));

        assertThatThrownBy(() -> service.create(request(TODAY, TODAY, item(12, 1)), STUDENT))
                .isInstanceOf(EquipmentUnavailableException.class).hasMessage("Equipo no disponible");

        verifyNoInteractions(usage, transitions);
        verify(loans, never()).save(any());
    }

    @Test
    void aRetiredOrUnknownEquipmentIsUnavailableAndNothingIsCreated() {
        withinLimits();
        when(catalog.lockForShare(anyCollection())).thenReturn(List.of(equipment(12, 3, true)));

        assertThatThrownBy(() -> service.create(request(TODAY, TODAY, item(12, 1), item(99, 1)), STUDENT))
                .isInstanceOf(EquipmentUnavailableException.class);

        verifyNoInteractions(usage, transitions);
        verify(loans, never()).save(any());
    }

    @Test
    void notEnoughUnitsRejectsWithTheDetailPerEquipmentAndCreatesNothing() {
        withinLimits();
        when(catalog.lockForShare(anyCollection())).thenReturn(List.of(equipment(12, 3, true)));
        when(usage.retainedUnits(anyCollection(), any(), any())).thenReturn(Map.of(12L, 2));

        assertThatThrownBy(() -> service.create(request(TODAY, TODAY.plusDays(1), item(12, 2)), STUDENT))
                .isInstanceOfSatisfying(InsufficientUnitsException.class, ex -> {
                    assertThat(ex.getMessage()).isEqualTo("Unidades insuficientes");
                    assertThat(ex.getProperties().get("items")).isEqualTo(
                            List.of(new InsufficientUnitsException.Shortage(12L, "Equipo 12", 2, 1)));
                });

        verifyNoInteractions(transitions);
        verify(loans, never()).save(any());
        verify(loanItems, never()).saveAll(anyCollection());
    }

    @Test
    void withSeveralEquipmentOneWithoutUnitsRejectsTheWholeRequest() {
        withinLimits();
        when(catalog.lockForShare(anyCollection())).thenReturn(List.of(equipment(5, 4, true), equipment(9, 1, true)));
        when(usage.retainedUnits(anyCollection(), any(), any())).thenReturn(Map.of(9L, 1));

        assertThatThrownBy(() -> service.create(request(TODAY, TODAY, item(5, 2), item(9, 1)), STUDENT))
                .isInstanceOfSatisfying(InsufficientUnitsException.class, ex -> assertThat(ex.getProperties().get("items"))
                        .isEqualTo(List.of(new InsufficientUnitsException.Shortage(9L, "Equipo 9", 1, 0))));

        verify(loans, never()).save(any());
        verify(loanItems, never()).saveAll(anyCollection());
        verifyNoInteractions(transitions);
    }

    @Test
    void reportsEveryShortEquipmentInTheOrderOfTheRequest() {
        withinLimits();
        when(catalog.lockForShare(anyCollection())).thenReturn(List.of(equipment(5, 1, true), equipment(9, 1, true)));
        when(usage.retainedUnits(anyCollection(), any(), any())).thenReturn(Map.of());

        assertThatThrownBy(() -> service.create(request(TODAY, TODAY, item(9, 3), item(5, 2)), STUDENT))
                .isInstanceOfSatisfying(InsufficientUnitsException.class, ex -> assertThat(ex.getProperties().get("items"))
                        .isEqualTo(List.of(new InsufficientUnitsException.Shortage(9L, "Equipo 9", 3, 1),
                                new InsufficientUnitsException.Shortage(5L, "Equipo 5", 2, 1))));
    }

    @Test
    void availabilityIsNeverNegativeWhenRetainedExceedsTheTotal() {
        withinLimits();
        when(catalog.lockForShare(anyCollection())).thenReturn(List.of(equipment(12, 1, true)));
        when(usage.retainedUnits(anyCollection(), any(), any())).thenReturn(Map.of(12L, 2));

        assertThatThrownBy(() -> service.create(request(TODAY, TODAY, item(12, 1)), STUDENT))
                .isInstanceOfSatisfying(InsufficientUnitsException.class, ex -> assertThat(ex.getProperties().get("items"))
                        .isEqualTo(List.of(new InsufficientUnitsException.Shortage(12L, "Equipo 12", 1, 0))));
    }

    // ---------------------------------------------------------------- findMine

    @Test
    void listsMyLoansNewestFirstWithItemsAndNamesReadInBulk() {
        Loan first = stored(2, STUDENT, LoanStatus.SOLICITADO, TODAY.plusDays(3), TODAY.plusDays(4));
        Loan second = stored(1, STUDENT, LoanStatus.RECHAZADO, TODAY.plusDays(1), TODAY.plusDays(2));
        ReflectionTestUtils.setField(second, "closureReason", ClosureReason.RECHAZO_MANUAL);
        ReflectionTestUtils.setField(second, "closureNote", "Equipo reservado para examen");
        ReflectionTestUtils.setField(second, "pickupDeadline", java.time.LocalDateTime.parse("2026-11-10T10:00:00"));
        when(loans.findMine(eq(STUDENT), eq(null), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(first, second), PageRequest.of(0, 20), 2));
        when(loanItems.findByLoanIdInAndDeletedAtIsNullOrderByLoanIdAscIdAsc(List.of(2L, 1L))).thenReturn(
                List.of(storedItem(second, 12, 1), storedItem(first, 12, 2), storedItem(first, 7, 1)));
        when(catalog.findSummaries(anyCollection())).thenReturn(Map.of(
                12L, new EquipmentSummaryView(12L, "TRI-3", "Trípode"),
                7L, new EquipmentSummaryView(7L, "CAM-1", "Cámara")));
        when(users.findSummaries(List.of(STUDENT))).thenReturn(
                Map.of(STUDENT, new UserSummaryView(STUDENT, "Ana Pérez", "ana@institucion.edu")));

        PageResponse<LoanSummaryResponse> page = service.findMine(STUDENT, null, PageRequest.of(0, 20));

        assertThat(page.totalElements()).isEqualTo(2);
        assertThat(page.content()).extracting(LoanSummaryResponse::id).containsExactly(2L, 1L);
        assertThat(page.content().get(0).requester()).isEqualTo("Ana Pérez");
        assertThat(page.content().get(0).items()).extracting("name", "quantity")
                .containsExactly(org.assertj.core.groups.Tuple.tuple("Trípode", 2),
                        org.assertj.core.groups.Tuple.tuple("Cámara", 1));
        assertThat(page.content().get(0).closureNote()).isNull();
        assertThat(page.content().get(0).pickupDeadline()).isNull();
        assertThat(page.content().get(1).pickupDeadline()).hasToString("2026-11-10T10:00-05:00");
        assertThat(page.content().get(1).status()).isEqualTo(LoanStatus.RECHAZADO);
        assertThat(page.content().get(1).closureNote()).isEqualTo("Equipo reservado para examen");
        verify(loanItems).findByLoanIdInAndDeletedAtIsNullOrderByLoanIdAscIdAsc(List.of(2L, 1L));
    }

    @Test
    void myLoansAreOrderedByCreationDescendingWithIdAsTieBreakerByDefault() {
        when(loans.findMine(eq(STUDENT), eq(LoanStatus.SOLICITADO), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(), PageRequest.of(0, 20), 0));

        PageResponse<LoanSummaryResponse> page = service.findMine(STUDENT, LoanStatus.SOLICITADO, PageRequest.of(0, 20));

        assertThat(page.content()).isEmpty();
        assertThat(page.totalElements()).isZero();
        ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
        verify(loans).findMine(eq(STUDENT), eq(LoanStatus.SOLICITADO), pageable.capture());
        assertThat(pageable.getValue().getSort()).isEqualTo(
                Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id")));
        verifyNoInteractions(loanItems, catalog);
    }

    @Test
    void myLoansAcceptTheStartDateOrderAndKeepTheRequestedDirection() {
        when(loans.findMine(eq(STUDENT), eq(null), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(), PageRequest.of(0, 10), 0));

        service.findMine(STUDENT, null, PageRequest.of(0, 10, Sort.by("startDate").ascending()));

        ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
        verify(loans).findMine(eq(STUDENT), eq(null), pageable.capture());
        assertThat(pageable.getValue().getSort())
                .isEqualTo(Sort.by(Sort.Order.asc("startDate"), Sort.Order.desc("id")));
    }

    @Test
    void myLoansRejectAnOrderOutsideTheWhitelist() {
        assertThatThrownBy(() -> service.findMine(STUDENT, null, PageRequest.of(0, 20, Sort.by("studentId"))))
                .isInstanceOf(ValidationException.class);

        verifyNoInteractions(loans);
    }

    // ---------------------------------------------------------------- findInbox

    @Test
    void theInboxListsPendingLoansOrderedByStartDateWithRequesterNamesReadInBulk() {
        Loan first = stored(2, 15, LoanStatus.SOLICITADO, TODAY.plusDays(1), TODAY.plusDays(2));
        Loan second = stored(1, 16, LoanStatus.SOLICITADO, TODAY.plusDays(3), TODAY.plusDays(4));
        when(loans.findInbox(eq(LoanStatus.SOLICITADO), eq(null), eq(null), eq(TODAY), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(first, second), PageRequest.of(0, 20), 2));
        when(loanItems.findByLoanIdInAndDeletedAtIsNullOrderByLoanIdAscIdAsc(List.of(2L, 1L)))
                .thenReturn(List.of(storedItem(second, 12, 1), storedItem(first, 12, 2)));
        when(catalog.findSummaries(anyCollection())).thenReturn(Map.of(12L, new EquipmentSummaryView(12L, "TRI-3", "Trípode")));
        when(users.findSummaries(anyCollection())).thenReturn(Map.of(
                15L, new UserSummaryView(15L, "Ana Pérez", "ana@institucion.edu"),
                16L, new UserSummaryView(16L, "Luis Gómez", "luis@institucion.edu")));

        PageResponse<LoanSummaryResponse> page = service.findInbox(null, null, null, PageRequest.of(0, 20));

        assertThat(page.totalElements()).isEqualTo(2);
        assertThat(page.content()).extracting(LoanSummaryResponse::id).containsExactly(2L, 1L);
        assertThat(page.content()).extracting(LoanSummaryResponse::requester).containsExactly("Ana Pérez", "Luis Gómez");
        assertThat(page.content().get(0).items()).extracting("name", "quantity")
                .containsExactly(org.assertj.core.groups.Tuple.tuple("Trípode", 2));
        verify(loanItems).findByLoanIdInAndDeletedAtIsNullOrderByLoanIdAscIdAsc(List.of(2L, 1L));
    }

    @Test
    void theInboxDefaultsToSolicitadoOrderedByStartDateAscendingWithIdAsTieBreaker() {
        when(loans.findInbox(any(), any(), any(), any(), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(), PageRequest.of(0, 20), 0));

        PageResponse<LoanSummaryResponse> page = service.findInbox(null, null, null, PageRequest.of(0, 20));

        assertThat(page.content()).isEmpty();
        ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
        verify(loans).findInbox(eq(LoanStatus.SOLICITADO), eq(null), eq(null), eq(TODAY), pageable.capture());
        assertThat(pageable.getValue().getSort()).isEqualTo(Sort.by(Sort.Order.asc("startDate"), Sort.Order.asc("id")));
        verifyNoInteractions(loanItems, catalog, users);
    }

    @Test
    void theInboxPassesTheStatusAndTheRangeAndKeepsTheRequestedOrder() {
        when(loans.findInbox(any(), any(), any(), any(), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(), PageRequest.of(0, 10), 0));

        service.findInbox(LoanStatus.APROBADO, TODAY, TODAY.plusDays(7),
                PageRequest.of(0, 10, Sort.by("createdAt").descending()));

        ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
        verify(loans).findInbox(eq(LoanStatus.APROBADO), eq(TODAY), eq(TODAY.plusDays(7)), eq(TODAY), pageable.capture());
        assertThat(pageable.getValue().getSort()).isEqualTo(Sort.by(Sort.Order.desc("createdAt"), Sort.Order.asc("id")));
    }

    @Test
    void theInboxRejectsAnOrderOutsideTheWhitelist() {
        assertThatThrownBy(() -> service.findInbox(null, null, null, PageRequest.of(0, 20, Sort.by("studentId"))))
                .isInstanceOf(ValidationException.class);

        verifyNoInteractions(loans);
    }

    @Test
    void theInboxRejectsAnEndBeforeTheStart() {
        assertThatThrownBy(() -> service.findInbox(null, TODAY.plusDays(3), TODAY, PageRequest.of(0, 20)))
                .isInstanceOf(ValidationException.class);

        verifyNoInteractions(loans);
    }

    // ---------------------------------------------------------------- findById

    private void detailOf(Loan loan) {
        when(loans.findByIdAndDeletedAtIsNull(loan.getId())).thenReturn(Optional.of(loan));
    }

    private void detailData(Loan loan, Long changedBy) {
        when(loanItems.findByLoanIdInAndDeletedAtIsNullOrderByLoanIdAscIdAsc(List.of(loan.getId())))
                .thenReturn(List.of(storedItem(loan, 12, 2)));
        LoanStatusHistory created = LoanStatusHistory.record(loan, null, LoanStatus.SOLICITADO, STUDENT, NOW);
        LoanStatusHistory closed = LoanStatusHistory.record(loan, LoanStatus.SOLICITADO, LoanStatus.RECHAZADO,
                changedBy, NOW.plusHours(1));
        when(history.findByLoanIdAndDeletedAtIsNullOrderByChangedAtAscIdAsc(loan.getId()))
                .thenReturn(List.of(created, closed));
        when(users.findSummaries(anyCollection())).thenReturn(Map.of(
                STUDENT, new UserSummaryView(STUDENT, "Ana Pérez", "ana@institucion.edu"),
                STAFF, new UserSummaryView(STAFF, "Luis Gómez", "luis@institucion.edu")));
        when(catalog.findSummaries(anyCollection()))
                .thenReturn(Map.of(12L, new EquipmentSummaryView(12L, "TRI-3", "Trípode")));
    }

    @Test
    void theOwnerSeesTheDetailWithItemsAndTheHistoryWithNames() {
        Loan loan = stored(154, STUDENT, LoanStatus.RECHAZADO, TODAY.plusDays(1), TODAY.plusDays(2));
        ReflectionTestUtils.setField(loan, "closureReason", ClosureReason.RECHAZO_MANUAL);
        ReflectionTestUtils.setField(loan, "closureNote", "Equipo reservado para examen");
        detailOf(loan);
        detailData(loan, STAFF);

        LoanResponse response = service.findById(154L, new AuthenticatedUser(STUDENT, Role.ESTUDIANTE));

        assertThat(response.requester()).isEqualTo("Ana Pérez");
        assertThat(response.status()).isEqualTo(LoanStatus.RECHAZADO);
        assertThat(response.closureReason()).isEqualTo(ClosureReason.RECHAZO_MANUAL);
        assertThat(response.closureNote()).isEqualTo("Equipo reservado para examen");
        assertThat(response.items()).singleElement().satisfies(line -> {
            assertThat(line.name()).isEqualTo("Trípode");
            assertThat(line.inventoryCode()).isEqualTo("TRI-3");
        });
        assertThat(response.statusHistory()).extracting("toStatus", "changedBy").containsExactly(
                org.assertj.core.groups.Tuple.tuple(LoanStatus.SOLICITADO, "Ana Pérez"),
                org.assertj.core.groups.Tuple.tuple(LoanStatus.RECHAZADO, "Luis Gómez"));
    }

    @Test
    void aReturnedLoanShowsTheReturnLinesOfEachItemFromOneBulkQuery() {
        Loan loan = stored(154, STUDENT, LoanStatus.DEVUELTO, TODAY, TODAY.plusDays(1));
        detailOf(loan);
        LoanItem item = storedItem(loan, 12, 2);
        ReflectionTestUtils.setField(item, "id", 900L);
        when(loanItems.findByLoanIdInAndDeletedAtIsNullOrderByLoanIdAscIdAsc(List.of(154L))).thenReturn(List.of(item));
        when(history.findByLoanIdAndDeletedAtIsNullOrderByChangedAtAscIdAsc(154L)).thenReturn(List.of());
        when(users.findSummaries(anyCollection())).thenReturn(Map.of(
                STUDENT, new UserSummaryView(STUDENT, "Ana Pérez", "ana@institucion.edu")));
        when(catalog.findSummaries(anyCollection()))
                .thenReturn(Map.of(12L, new EquipmentSummaryView(12L, "TRI-3", "Trípode")));
        when(itemReturns.findByLoanItemIdInAndDeletedAtIsNullOrderByLoanItemIdAscConditionAscIdAsc(List.of(900L)))
                .thenReturn(List.of(returnLine(item, 900L, ReturnCondition.BUENO, 1, null),
                        returnLine(item, 900L, ReturnCondition.CON_DESPERFECTOS, 1, "Rayón en la carcasa")));

        LoanResponse response = service.findById(154L, new AuthenticatedUser(STUDENT, Role.ESTUDIANTE));

        assertThat(response.items()).singleElement().satisfies(line -> assertThat(line.returns())
                .extracting("condition", "quantity", "notes").containsExactly(
                        org.assertj.core.groups.Tuple.tuple(ReturnCondition.BUENO, 1, null),
                        org.assertj.core.groups.Tuple.tuple(ReturnCondition.CON_DESPERFECTOS, 1,
                                "Rayón en la carcasa")));
        verify(itemReturns, times(1))
                .findByLoanItemIdInAndDeletedAtIsNullOrderByLoanItemIdAscConditionAscIdAsc(anyCollection());
    }

    @Test
    void aLoanThatIsNotReturnedHasEmptyReturnsAndSkipsTheQuery() {
        Loan loan = stored(154, STUDENT, LoanStatus.ENTREGADO, TODAY, TODAY.plusDays(1));
        detailOf(loan);
        detailData(loan, STAFF);

        LoanResponse response = service.findById(154L, new AuthenticatedUser(STUDENT, Role.ESTUDIANTE));

        assertThat(response.items()).singleElement().satisfies(line -> assertThat(line.returns()).isEmpty());
        verifyNoInteractions(itemReturns);
    }

    private static LoanItemReturn returnLine(LoanItem item, long itemId, ReturnCondition condition, int quantity,
            String notes) {
        LoanItemReturn line = LoanItemReturn.of(item, condition, quantity, notes);
        ReflectionTestUtils.setField(line, "loanItemId", itemId);
        return line;
    }

    @Test
    void aSystemTransitionShowsNoAuthorInTheHistory() {
        Loan loan = stored(154, STUDENT, LoanStatus.RECHAZADO, TODAY.minusDays(2), TODAY.minusDays(1));
        ReflectionTestUtils.setField(loan, "closureReason", ClosureReason.SIN_RESOLVER_A_TIEMPO);
        detailOf(loan);
        detailData(loan, null);

        LoanResponse response = service.findById(154L, new AuthenticatedUser(STUDENT, Role.ESTUDIANTE));

        assertThat(response.closureNote()).isEqualTo("Sin resolver a tiempo");
        assertThat(response.statusHistory().get(1).changedBy()).isNull();
    }

    @Test
    void aStudentAskingForSomeoneElsesLoanGetsTheSame404AsForAMissingOne() {
        Loan other = stored(154, 99L, LoanStatus.SOLICITADO, TODAY, TODAY);
        detailOf(other);
        when(loans.findByIdAndDeletedAtIsNull(777L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.findById(154L, new AuthenticatedUser(STUDENT, Role.ESTUDIANTE)))
                .isInstanceOfSatisfying(LoanNotFoundException.class, ex -> {
                    assertThat(ex.getCode()).isEqualTo(ErrorCode.LOAN_NOT_FOUND);
                    assertThat(ex.getMessage()).isEqualTo("Préstamo no encontrado");
                });
        assertThatThrownBy(() -> service.findById(777L, new AuthenticatedUser(STUDENT, Role.ESTUDIANTE)))
                .isInstanceOf(LoanNotFoundException.class).hasMessage("Préstamo no encontrado");

        verifyNoInteractions(loanItems, history, users, catalog);
    }

    @Test
    void staffAndAdminSeeAnyLoan() {
        Loan other = stored(154, STUDENT, LoanStatus.SOLICITADO, TODAY, TODAY);
        detailOf(other);
        detailData(other, STAFF);

        assertThat(service.findById(154L, new AuthenticatedUser(STAFF, Role.ENCARGADO)).id()).isEqualTo(154L);
        assertThat(service.findById(154L, new AuthenticatedUser(1L, Role.ADMIN)).id()).isEqualTo(154L);
    }

    @Test
    void aMissingLoanIsNotFoundForStaffToo() {
        when(loans.findByIdAndDeletedAtIsNull(5L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.findById(5L, new AuthenticatedUser(STAFF, Role.ENCARGADO)))
                .isInstanceOf(LoanNotFoundException.class);
    }

    // ---------------------------------------------------------------- eligibility

    @Test
    void eligibilityReportsTheLoansInProgressTheLimitAndTheOverdueBlock() {
        when(loans.countInProgress(STUDENT, TODAY, NOW)).thenReturn(2L);
        when(loans.countOverdueUnreturned(STUDENT, TODAY)).thenReturn(1L);

        LoanEligibilityResponse response = service.eligibility(STUDENT);

        assertThat(response).isEqualTo(new LoanEligibilityResponse(2, 3, true));
    }

    @Test
    void eligibilityWithoutOverdueLoans() {
        when(loans.countInProgress(STUDENT, TODAY, NOW)).thenReturn(0L);
        when(loans.countOverdueUnreturned(STUDENT, TODAY)).thenReturn(0L);

        assertThat(service.eligibility(STUDENT)).isEqualTo(new LoanEligibilityResponse(0, 3, false));
    }

    // ---------------------------------------------------------------- H-01: la hora se lee despues del bloqueo

    @Test
    void theClockIsReadAfterTheStudentLockSoAWaitThatCrossesMidnightRejectsAYesterdayStart() {
        MutableClock clock = new MutableClock(LocalDateTime.of(2026, 11, 10, 23, 59, 58).atZone(BOGOTA).toInstant(),
                BOGOTA);
        LoanService slow = new LoanService(loans, loanItems, itemReturns, history, transitions, users, catalog, usage,
                new LoanMapperImpl(new TimeMapper(BOGOTA)), clock);
        when(users.lockStudentForUpdate(STUDENT)).thenAnswer(call -> {
            clock.advance(java.time.Duration.ofSeconds(5)); // la espera del bloqueo cruza la medianoche
            return new StudentLockSnapshot(STUDENT, "Ana Pérez", true);
        });

        assertThatThrownBy(() -> slow.create(request(TODAY, TODAY, item(12, 1)), STUDENT))
                .isInstanceOfSatisfying(ValidationException.class, ex -> assertThat(ex.getProperties().get("errors"))
                        .isEqualTo(List.of(new FieldErrorDetail("startDate",
                                "La fecha de inicio no puede ser anterior a hoy"))));

        verifyNoInteractions(catalog, usage, transitions);
        verify(loans, never()).save(any());
    }
}
