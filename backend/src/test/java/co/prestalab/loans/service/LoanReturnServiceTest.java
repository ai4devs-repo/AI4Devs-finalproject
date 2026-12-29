package co.prestalab.loans.service;

import co.prestalab.support.MutableClock;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import co.prestalab.auth.api.UserDirectoryService;
import co.prestalab.auth.api.UserSummaryView;
import co.prestalab.catalog.api.EquipmentCatalogService;
import co.prestalab.catalog.api.EquipmentSummaryView;
import co.prestalab.loans.domain.LoanStatus;
import co.prestalab.loans.dto.LoanSummaryResponse;
import co.prestalab.loans.mapper.LoanMapper;
import co.prestalab.loans.repository.AffectedLoanRepository;
import java.util.Map;
import co.prestalab.loans.mapper.LoanMapperImpl;
import co.prestalab.shared.mapper.TimeMapper;
import co.prestalab.loans.domain.ReturnCondition;
import co.prestalab.loans.dto.LoanResponse;
import co.prestalab.loans.dto.LoanReturnItemRequest;
import co.prestalab.loans.dto.LoanReturnLineRequest;
import co.prestalab.loans.dto.LoanReturnRequest;
import co.prestalab.loans.dto.LoanReturnResponse;
import co.prestalab.loans.entity.Loan;
import co.prestalab.loans.entity.LoanItem;
import co.prestalab.loans.entity.LoanItemReturn;
import co.prestalab.loans.exception.InvalidLoanTransitionException;
import co.prestalab.loans.exception.LoanNotFoundException;
import co.prestalab.loans.repository.LoanItemRepository;
import co.prestalab.loans.repository.LoanItemReturnRepository;
import co.prestalab.loans.repository.LoanRepository;
import co.prestalab.shared.exception.BadRequestException;
import co.prestalab.shared.exception.BusinessException;
import co.prestalab.shared.exception.ConcurrentModificationException;
import co.prestalab.shared.exception.ErrorCode;
import co.prestalab.shared.exception.FieldErrorDetail;
import co.prestalab.shared.exception.ValidationException;
import co.prestalab.shared.security.AuthenticatedUser;
import co.prestalab.shared.security.Role;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

/** HU-05c: registrar la devolucion. Hoy es el 15 de noviembre de 2026 a las 11:00 AM. */
@ExtendWith(MockitoExtension.class)
class LoanReturnServiceTest {

    private static final ZoneId BOGOTA = ZoneId.of("America/Bogota");
    private static final LocalDate TODAY = LocalDate.of(2026, 11, 15);
    private static final LocalDateTime NOW = TODAY.atTime(11, 0);
    private static final long LOAN_ID = 154L;
    private static final AuthenticatedUser STAFF = new AuthenticatedUser(3L, Role.ENCARGADO);
    private static final AuthenticatedUser ADMIN = new AuthenticatedUser(1L, Role.ADMIN);

    @Mock
    private LoanRepository loans;
    @Mock
    private LoanItemRepository loanItems;
    @Mock
    private LoanItemReturnRepository itemReturns;
    @Mock
    private LoanTransitionService transitions;
    @Mock
    private LoanService loanService;
    @Mock
    private EquipmentCatalogService catalog;
    @Mock
    private UserDirectoryService users;
    @Mock
    private AffectedLoanRepository affectedLoans;
    private final LoanMapper mapper = new LoanMapperImpl(new TimeMapper(BOGOTA));

    private LoanReturnService service;

    @BeforeEach
    void setUp() {
        Clock clock = Clock.fixed(NOW.atZone(BOGOTA).toInstant(), BOGOTA);
        service = new LoanReturnService(loans, loanItems, itemReturns, transitions, loanService, catalog, users,
                affectedLoans, mapper, clock);
    }

    // ---------------------------------------------------------------- ayudas

    private static Loan delivered(LoanStatus status) {
        Loan loan = Loan.request(15L, TODAY.minusDays(2), TODAY.minusDays(1));
        ReflectionTestUtils.setField(loan, "id", LOAN_ID);
        loan.approve(3L, TODAY.minusDays(3).atTime(9, 0), TODAY.minusDays(2).atTime(10, 0));
        loan.deliver(3L, TODAY.minusDays(2).atTime(9, 0));
        if (status == LoanStatus.VENCIDO) {
            loan.markOverdue();
        }
        return loan;
    }

    private Loan stored(Loan loan) {
        when(loans.findActiveByIdForUpdate(LOAN_ID)).thenReturn(Optional.of(loan));
        return loan;
    }

    private static LoanItem item(Loan loan, long equipmentId, int quantity) {
        LoanItem item = LoanItem.of(loan, equipmentId, quantity);
        ReflectionTestUtils.setField(item, "loanId", LOAN_ID);
        return item;
    }

    private void items(LoanItem... items) {
        when(loanItems.findByLoanIdInAndDeletedAtIsNullOrderByLoanIdAscIdAsc(List.of(LOAN_ID)))
                .thenReturn(List.of(items));
    }

    private static LoanReturnLineRequest line(ReturnCondition condition, int quantity, String notes) {
        return new LoanReturnLineRequest(condition, quantity, notes);
    }

    private static LoanReturnItemRequest forEquipment(long equipmentId, LoanReturnLineRequest... lines) {
        return new LoanReturnItemRequest(equipmentId, List.of(lines));
    }

    private static LoanReturnRequest request(LoanReturnItemRequest... items) {
        return new LoanReturnRequest(List.of(items));
    }

    private void commitAndRespond(AuthenticatedUser actor) {
        when(transitions.commitTransition(any(Loan.class), any(LoanStatus.class), any(), any(LocalDateTime.class)))
                .thenAnswer(call -> call.getArgument(0));
        when(loanService.findById(LOAN_ID, actor)).thenReturn(new LoanResponse(LOAN_ID, LoanStatus.DEVUELTO, null,
                null, null, "Ana Pérez", List.of(), null, null, null, null, null, null, null, List.of(), null));
    }

    private static List<FieldErrorDetail> errorsOf(Throwable thrown) {
        @SuppressWarnings("unchecked")
        List<FieldErrorDetail> errors = (List<FieldErrorDetail>) ((BusinessException) thrown).getProperties()
                .get("errors");
        return errors;
    }

    // ---------------------------------------------------------------- PLAB-22

    private static AffectedLoanRepository.ApprovedRequestRow row(long loanId, long equipmentId, int quantity) {
        return new AffectedLoanRepository.ApprovedRequestRow() {
            @Override
            public Long getLoanId() {
                return loanId;
            }

            @Override
            public Long getEquipmentId() {
                return equipmentId;
            }

            @Override
            public Integer getQuantity() {
                return quantity;
            }
        };
    }

    @Test
    void damagedUnitsAreSubtractedFromTheTotalAndBueno_DoesNotTouchTheCatalog() {
        Loan loan = stored(delivered(LoanStatus.ENTREGADO));
        items(item(loan, 12, 2));
        commitAndRespond(STAFF);
        when(catalog.decreaseTotalUnits(Map.of(12L, 1))).thenReturn(Map.of(12L, 4));
        when(affectedLoans.findApprovedRequests(any(), eq(NOW))).thenReturn(List.of());

        LoanReturnResponse result = service.registerReturn(LOAN_ID, request(forEquipment(12,
                line(ReturnCondition.BUENO, 1, null), line(ReturnCondition.DANADO, 1, "Teclado roto"))), STAFF);

        assertThat(result.affectedApprovedLoans()).isEmpty();
        InOrder order = inOrder(transitions, catalog);
        order.verify(transitions).commitTransition(any(Loan.class), eq(LoanStatus.ENTREGADO), eq(3L), eq(NOW));
        order.verify(catalog).decreaseTotalUnits(Map.of(12L, 1));
    }

    @Test
    void aLoanWithoutDamageNeverCallsTheCatalogNorTheAffectedQuery() {
        Loan loan = stored(delivered(LoanStatus.ENTREGADO));
        items(item(loan, 12, 2));
        commitAndRespond(STAFF);

        service.registerReturn(LOAN_ID, request(forEquipment(12, line(ReturnCondition.CON_DESPERFECTOS, 2, "Rayón"))),
                STAFF);

        verifyNoInteractions(catalog, affectedLoans);
    }

    @Test
    void damagedAndLostUnitsOfTheSameEquipmentAreAddedUp() {
        Loan loan = stored(delivered(LoanStatus.ENTREGADO));
        items(item(loan, 12, 3), item(loan, 5, 1));
        commitAndRespond(STAFF);
        when(catalog.decreaseTotalUnits(Map.of(5L, 1, 12L, 3))).thenReturn(Map.of(5L, 0, 12L, 2));

        service.registerReturn(LOAN_ID, request(
                forEquipment(12, line(ReturnCondition.DANADO, 1, "Rota"), line(ReturnCondition.PERDIDO, 2, "Extravío")),
                forEquipment(5, line(ReturnCondition.PERDIDO, 1, "Extravío"))), STAFF);

        verify(catalog).decreaseTotalUnits(Map.of(5L, 1, 12L, 3));
    }

    @Test
    void approvedLoansAskingMoreThanTheNewTotalAreListedAsAffected() {
        Loan loan = stored(delivered(LoanStatus.ENTREGADO));
        commitAndRespond(STAFF);
        when(catalog.decreaseTotalUnits(Map.of(12L, 1))).thenReturn(Map.of(12L, 1));
        // C-4: el 300 pide 2 (> 1) y se avisa; el 301 pide 1 (= total) y no; no se suman entre si.
        when(affectedLoans.findApprovedRequests(any(), eq(NOW)))
                .thenReturn(List.of(row(300, 12, 2), row(301, 12, 1)));
        Loan approved = Loan.request(20L, TODAY.plusDays(3), TODAY.plusDays(4));
        ReflectionTestUtils.setField(approved, "id", 300L);
        LoanItem approvedItem = item(approved, 12, 2);
        ReflectionTestUtils.setField(approvedItem, "loanId", 300L);
        when(loans.findAllById(any())).thenReturn(List.of(approved));
        when(loanItems.findByLoanIdInAndDeletedAtIsNullOrderByLoanIdAscIdAsc(any())).thenAnswer(call -> {
            Object ids = call.getArgument(0);
            return ids.toString().equals("[" + LOAN_ID + "]") ? List.of(item(loan, 12, 2))
                    : List.of(approvedItem);
        });
        when(catalog.findSummaries(any())).thenReturn(Map.of(12L, new EquipmentSummaryView(12L, "CAM-1", "Cámara")));
        when(users.findSummaries(any())).thenReturn(Map.of(20L, new UserSummaryView(20L, "Luis Gómez", "l@x.co")));

        LoanReturnResponse result = service.registerReturn(LOAN_ID, request(forEquipment(12,
                line(ReturnCondition.BUENO, 1, null), line(ReturnCondition.PERDIDO, 1, "Extravío"))), STAFF);

        assertThat(result.affectedApprovedLoans()).extracting(LoanSummaryResponse::id, LoanSummaryResponse::requester)
                .containsExactly(org.assertj.core.groups.Tuple.tuple(300L, "Luis Gómez"));
        assertThat(result.affectedApprovedLoans().get(0).items()).hasSize(1);
        assertThat(result.affectedApprovedLoans().get(0).items().get(0).quantity()).isEqualTo(2);
    }

    @Test
    void noOneIsAffectedWhenEveryApprovedLoanStillFits() {
        Loan loan = stored(delivered(LoanStatus.ENTREGADO));
        items(item(loan, 12, 1));
        commitAndRespond(STAFF);
        when(catalog.decreaseTotalUnits(Map.of(12L, 1))).thenReturn(Map.of(12L, 2));
        when(affectedLoans.findApprovedRequests(any(), eq(NOW))).thenReturn(List.of(row(300, 12, 2)));

        LoanReturnResponse result = service.registerReturn(LOAN_ID,
                request(forEquipment(12, line(ReturnCondition.DANADO, 1, "Rota"))), STAFF);

        assertThat(result.affectedApprovedLoans()).isEmpty();
        verify(loans, never()).findAllById(any());
    }

    @Test
    void aMissingNoteOnDamagedUnitsIsNotCheckedHereButAMismatchStillPreventsAnyReduction() {
        Loan loan = stored(delivered(LoanStatus.ENTREGADO));
        items(item(loan, 12, 2));

        assertThatThrownBy(() -> service.registerReturn(LOAN_ID,
                request(forEquipment(12, line(ReturnCondition.DANADO, 1, "Rota"))), STAFF))
                .isInstanceOf(BadRequestException.class);

        verifyNoInteractions(catalog, affectedLoans);
    }

    // ---------------------------------------------------------------- camino feliz

    @Test
    void returnsADeliveredLoanRecordingWhoAndWhenAndSavingTheLines() {
        Loan loan = stored(delivered(LoanStatus.ENTREGADO));
        items(item(loan, 12, 2));
        commitAndRespond(STAFF);

        LoanReturnResponse result = service.registerReturn(LOAN_ID, request(forEquipment(12,
                line(ReturnCondition.BUENO, 1, null),
                line(ReturnCondition.CON_DESPERFECTOS, 1, "  Rayón en la carcasa "))), STAFF);

        assertThat(result.loan().status()).isEqualTo(LoanStatus.DEVUELTO);
        assertThat(result.affectedApprovedLoans()).isEmpty();
        ArgumentCaptor<Loan> changed = ArgumentCaptor.forClass(Loan.class);
        verify(transitions).commitTransition(changed.capture(), eq(LoanStatus.ENTREGADO), eq(3L), eq(NOW));
        assertThat(changed.getValue().getStatus()).isEqualTo(LoanStatus.DEVUELTO);
        assertThat(changed.getValue().getReturnedBy()).isEqualTo(3L);
        assertThat(changed.getValue().getReturnedAt()).isEqualTo(NOW);
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<LoanItemReturn>> saved = ArgumentCaptor.forClass(List.class);
        verify(itemReturns).saveAll(saved.capture());
        assertThat(saved.getValue()).extracting("condition", "quantity", "notes").containsExactly(
                org.assertj.core.groups.Tuple.tuple(ReturnCondition.BUENO, 1, null),
                org.assertj.core.groups.Tuple.tuple(ReturnCondition.CON_DESPERFECTOS, 1, "Rayón en la carcasa"));
    }

    @Test
    void anOverdueLoanIsReturnedFromVencido() {
        Loan loan = stored(delivered(LoanStatus.VENCIDO));
        items(item(loan, 12, 2));
        commitAndRespond(STAFF);

        service.registerReturn(LOAN_ID, request(forEquipment(12, line(ReturnCondition.BUENO, 2, null))), STAFF);

        verify(transitions).commitTransition(any(Loan.class), eq(LoanStatus.VENCIDO), eq(3L), eq(NOW));
    }

    @Test
    void anAdminIsTheRegisteredReceiver() {
        Loan loan = stored(delivered(LoanStatus.ENTREGADO));
        items(item(loan, 12, 1));
        commitAndRespond(ADMIN);

        service.registerReturn(LOAN_ID, request(forEquipment(12, line(ReturnCondition.BUENO, 1, null))), ADMIN);

        verify(transitions).commitTransition(any(Loan.class), eq(LoanStatus.ENTREGADO), eq(1L), any());
    }

    @Test
    void aLoanWithSeveralEquipmentsIsReturnedWhenEachSumMatches() {
        Loan loan = stored(delivered(LoanStatus.ENTREGADO));
        items(item(loan, 12, 2), item(loan, 13, 1));
        commitAndRespond(STAFF);

        service.registerReturn(LOAN_ID, request(
                forEquipment(13, line(ReturnCondition.BUENO, 1, null)),
                forEquipment(12, line(ReturnCondition.BUENO, 2, null))), STAFF);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<LoanItemReturn>> saved = ArgumentCaptor.forClass(List.class);
        verify(itemReturns).saveAll(saved.capture());
        assertThat(saved.getValue()).extracting("quantity").containsExactly(2, 1);
    }

    @Test
    void writesLinesBeforeTheTransitionAndTheResponseAfterIt() {
        Loan loan = stored(delivered(LoanStatus.ENTREGADO));
        items(item(loan, 12, 1));
        commitAndRespond(STAFF);

        service.registerReturn(LOAN_ID, request(forEquipment(12, line(ReturnCondition.BUENO, 1, null))), STAFF);

        InOrder order = inOrder(loans, itemReturns, transitions, loanService);
        order.verify(loans).findActiveByIdForUpdate(LOAN_ID);
        order.verify(itemReturns).saveAll(any());
        order.verify(transitions).commitTransition(any(Loan.class), any(LoanStatus.class), any(), any());
        order.verify(loanService).findById(LOAN_ID, STAFF);
    }

    // ---------------------------------------------------------------- errores de estado

    @Test
    void anUnknownLoanIsNotFound() {
        when(loans.findActiveByIdForUpdate(LOAN_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.registerReturn(LOAN_ID,
                request(forEquipment(12, line(ReturnCondition.BUENO, 1, null))), STAFF))
                .isInstanceOf(LoanNotFoundException.class);
        verifyNoInteractions(itemReturns, transitions);
    }

    @Test
    void aLoanThatWasNeverDeliveredIsRejectedWithTheStoryMessage() {
        Loan approved = Loan.request(15L, TODAY, TODAY);
        ReflectionTestUtils.setField(approved, "id", LOAN_ID);
        approved.approve(3L, TODAY.atTime(9, 0), TODAY.atTime(11, 0));
        stored(approved);

        assertThatThrownBy(() -> service.registerReturn(LOAN_ID,
                request(forEquipment(12, line(ReturnCondition.BUENO, 1, null))), STAFF))
                .isInstanceOf(InvalidLoanTransitionException.class)
                .hasMessage("El préstamo no ha sido entregado")
                .extracting(e -> ((BusinessException) e).getCode()).isEqualTo(ErrorCode.LOAN_NOT_DELIVERED);
        verifyNoInteractions(itemReturns, transitions);
    }

    @Test
    void anAlreadyReturnedLoanIsRejectedAsNotDelivered() {
        Loan loan = delivered(LoanStatus.ENTREGADO);
        loan.registerReturn(3L, NOW.minusHours(1));
        stored(loan);

        assertThatThrownBy(() -> service.registerReturn(LOAN_ID,
                request(forEquipment(12, line(ReturnCondition.BUENO, 1, null))), STAFF))
                .isInstanceOf(InvalidLoanTransitionException.class)
                .extracting(e -> ((BusinessException) e).getCode()).isEqualTo(ErrorCode.LOAN_NOT_DELIVERED);
        verify(itemReturns, never()).saveAll(any());
    }

    @Test
    void aLostRaceOnTheConditionalUpdateAnswersConcurrentModification() {
        Loan loan = stored(delivered(LoanStatus.ENTREGADO));
        items(item(loan, 12, 1));
        when(transitions.commitTransition(any(Loan.class), any(LoanStatus.class), any(), any(LocalDateTime.class)))
                .thenThrow(new ConcurrentModificationException());

        assertThatThrownBy(() -> service.registerReturn(LOAN_ID,
                request(forEquipment(12, line(ReturnCondition.BUENO, 1, null))), STAFF))
                .isInstanceOf(ConcurrentModificationException.class);
        verifyNoInteractions(loanService);
    }

    // ---------------------------------------------------------------- cantidades

    @Test
    void aSumBelowWhatWasLentIsRejected() {
        Loan loan = stored(delivered(LoanStatus.ENTREGADO));
        items(item(loan, 12, 2));

        assertThatThrownBy(() -> service.registerReturn(LOAN_ID,
                request(forEquipment(12, line(ReturnCondition.BUENO, 1, null))), STAFF))
                .isInstanceOf(BadRequestException.class)
                .hasMessage("Las unidades indicadas no coinciden con las prestadas")
                .extracting(e -> ((BusinessException) e).getCode()).isEqualTo(ErrorCode.RETURN_QUANTITIES_MISMATCH);
        verify(itemReturns, never()).saveAll(any());
        verifyNoInteractions(transitions);
    }

    @Test
    void aSumAboveWhatWasLentIsRejected() {
        Loan loan = stored(delivered(LoanStatus.ENTREGADO));
        items(item(loan, 12, 2));

        assertThatThrownBy(() -> service.registerReturn(LOAN_ID, request(forEquipment(12,
                line(ReturnCondition.BUENO, 2, null), line(ReturnCondition.CON_DESPERFECTOS, 1, "Rayón"))), STAFF))
                .isInstanceOf(BadRequestException.class)
                .extracting(e -> ((BusinessException) e).getCode()).isEqualTo(ErrorCode.RETURN_QUANTITIES_MISMATCH);
    }

    @Test
    void aMissingEquipmentOfTheLoanDoesNotMatchEither() {
        Loan loan = stored(delivered(LoanStatus.ENTREGADO));
        items(item(loan, 12, 2), item(loan, 13, 1));

        assertThatThrownBy(() -> service.registerReturn(LOAN_ID,
                request(forEquipment(12, line(ReturnCondition.BUENO, 2, null))), STAFF))
                .isInstanceOf(BadRequestException.class)
                .extracting(e -> ((BusinessException) e).getCode()).isEqualTo(ErrorCode.RETURN_QUANTITIES_MISMATCH);
    }

    @Test
    void anEquipmentThatIsNotInTheLoanIsAFieldError() {
        Loan loan = stored(delivered(LoanStatus.ENTREGADO));
        items(item(loan, 12, 1));

        assertThatThrownBy(() -> service.registerReturn(LOAN_ID, request(
                forEquipment(12, line(ReturnCondition.BUENO, 1, null)),
                forEquipment(99, line(ReturnCondition.BUENO, 1, null))), STAFF))
                .isInstanceOf(ValidationException.class)
                .satisfies(e -> assertThat(errorsOf(e)).containsExactly(
                        new FieldErrorDetail("items[1].equipmentId", "El equipo no pertenece al préstamo")));
        verify(itemReturns, never()).saveAll(any());
    }

    @Test
    void aRepeatedEquipmentOrConditionIsRejectedBeforeTouchingTheDatabase() {
        assertThatThrownBy(() -> service.registerReturn(LOAN_ID, request(
                forEquipment(12, line(ReturnCondition.BUENO, 1, null), line(ReturnCondition.BUENO, 1, null)),
                forEquipment(12, line(ReturnCondition.BUENO, 1, null))), STAFF))
                .isInstanceOf(ValidationException.class)
                .satisfies(e -> assertThat(errorsOf(e)).containsExactly(
                        new FieldErrorDetail("items[0].lines[1].condition", "Cada condición solo puede aparecer una vez"),
                        new FieldErrorDetail("items[1].equipmentId", "Cada equipo solo puede aparecer una vez")));
        verifyNoInteractions(loans, loanItems, itemReturns, transitions);
    }

    // ---------------------------------------------------------------- H-01: la hora se lee despues del bloqueo

    @Test
    void theReturnInstantIsReadAfterTheLoanLock() {
        MutableClock clock = new MutableClock(NOW.atZone(BOGOTA).toInstant(), BOGOTA);
        LoanReturnService slow = new LoanReturnService(loans, loanItems, itemReturns, transitions, loanService, catalog,
                users, affectedLoans, mapper, clock);
        Loan loan = delivered(LoanStatus.ENTREGADO);
        when(loans.findActiveByIdForUpdate(LOAN_ID)).thenAnswer(call -> {
            clock.advance(java.time.Duration.ofSeconds(5));
            return Optional.of(loan);
        });
        items(item(loan, 12, 2));
        commitAndRespond(STAFF);

        slow.registerReturn(LOAN_ID, request(forEquipment(12, line(ReturnCondition.BUENO, 2, null))), STAFF);

        verify(transitions).commitTransition(any(Loan.class), eq(LoanStatus.ENTREGADO), eq(3L), eq(NOW.plusSeconds(5)));
    }
}
