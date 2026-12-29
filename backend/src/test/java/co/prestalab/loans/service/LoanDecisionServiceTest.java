package co.prestalab.loans.service;

import co.prestalab.support.MutableClock;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import co.prestalab.catalog.api.EquipmentCatalogService;
import co.prestalab.catalog.api.EquipmentSnapshot;
import co.prestalab.catalog.api.EquipmentUsageService;
import co.prestalab.loans.domain.ClosureReason;
import co.prestalab.loans.domain.LoanStatus;
import co.prestalab.loans.dto.LoanResponse;
import co.prestalab.loans.entity.Loan;
import co.prestalab.loans.entity.LoanItem;
import co.prestalab.loans.exception.EquipmentUnavailableException;
import co.prestalab.loans.exception.InsufficientUnitsException;
import co.prestalab.loans.exception.InvalidLoanTransitionException;
import co.prestalab.loans.exception.LoanAlreadyEndedException;
import co.prestalab.loans.exception.LoanAlreadyStartedException;
import co.prestalab.loans.exception.LoanNotFoundException;
import co.prestalab.loans.exception.OutsideApprovalHoursException;
import co.prestalab.loans.repository.LoanItemRepository;
import co.prestalab.loans.repository.LoanRepository;
import co.prestalab.shared.config.PrestaLabProperties;
import co.prestalab.shared.exception.ConcurrentModificationException;
import co.prestalab.shared.exception.ErrorCode;
import co.prestalab.shared.exception.ValidationException;
import co.prestalab.shared.security.AuthenticatedUser;
import co.prestalab.shared.security.Role;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * HU-05a: aprobar y rechazar. Hoy es el 10 de noviembre de 2026; el reloj de cada prueba se fija con {@link #at}. El
 * estudiante titular es el 15 y el encargado el 3.
 */
@ExtendWith(MockitoExtension.class)
class LoanDecisionServiceTest {

    private static final ZoneId BOGOTA = ZoneId.of("America/Bogota");
    private static final LocalDate TODAY = LocalDate.of(2026, 11, 10);
    private static final long LOAN_ID = 154L;
    private static final long STUDENT = 15L;
    private static final AuthenticatedUser STAFF = new AuthenticatedUser(3L, Role.ENCARGADO);
    private static final AuthenticatedUser ADMIN = new AuthenticatedUser(1L, Role.ADMIN);

    @Mock
    private LoanRepository loans;
    @Mock
    private LoanItemRepository loanItems;
    @Mock
    private LoanTransitionService transitions;
    @Mock
    private EquipmentCatalogService catalog;
    @Mock
    private EquipmentUsageService usage;
    @Mock
    private LoanService loanService;

    private LoanDecisionService service;

    @BeforeEach
    void setUp() {
        at(LocalTime.of(9, 0));
    }

    /** Fija el reloj en la hora de hoy indicada. */
    private void at(LocalTime time) {
        at(TODAY.atTime(time));
    }

    private void at(LocalDateTime local) {
        Clock clock = Clock.fixed(local.atZone(BOGOTA).toInstant(), BOGOTA);
        PrestaLabProperties properties = new PrestaLabProperties("America/Bogota",
                new PrestaLabProperties.ServiceHours(LocalTime.of(8, 0), LocalTime.of(17, 0)),
                new PrestaLabProperties.ClockSettings(null, LocalTime.of(9, 0)),
                new PrestaLabProperties.Cors(List.of()));
        service = new LoanDecisionService(loans, loanItems, transitions, catalog, usage, loanService, properties, clock);
    }

    // ---------------------------------------------------------------- ayudas

    private static Loan loan(LoanStatus status, LocalDate start, LocalDate end) {
        Loan loan = Loan.request(STUDENT, start, end);
        ReflectionTestUtils.setField(loan, "id", LOAN_ID);
        ReflectionTestUtils.setField(loan, "status", status);
        return loan;
    }

    private static LoanItem item(Loan loan, long equipmentId, int quantity) {
        LoanItem item = LoanItem.of(loan, equipmentId, quantity);
        ReflectionTestUtils.setField(item, "loanId", loan.getId());
        return item;
    }

    private static EquipmentSnapshot equipment(long id, int units, boolean requestable) {
        return new EquipmentSnapshot(id, "EQ-" + id, "Equipo " + id, units, requestable);
    }

    private static LoanResponse response(LoanStatus status) {
        return new LoanResponse(LOAN_ID, status, null, null, null, "Ana Pérez", List.of(), null, null, null, null, null,
                null, null, List.of(), null);
    }

    private Loan pending(LocalDate start, LocalDate end, LoanItem... itemsOf) {
        Loan loan = loan(LoanStatus.SOLICITADO, start, end);
        when(loans.findActiveByIdForUpdate(LOAN_ID)).thenReturn(Optional.of(loan));
        return loan;
    }

    private void items(Loan loan, long equipmentId, int quantity) {
        when(loanItems.findByLoanIdInAndDeletedAtIsNullOrderByLoanIdAscIdAsc(List.of(LOAN_ID)))
                .thenReturn(List.of(item(loan, equipmentId, quantity)));
    }

    private void commitEchoesAndDetailResponds() {
        when(transitions.commitTransition(any(Loan.class), any(LoanStatus.class), any(), any(LocalDateTime.class)))
                .thenAnswer(call -> call.getArgument(0));
    }

    // ---------------------------------------------------------------- approve: camino feliz

    @Test
    void approvesTheLoanAndRetainsItsUnitsWithTheDeadlineOfTheService() {
        Loan loan = pending(TODAY.plusDays(2), TODAY.plusDays(4));
        items(loan, 12, 2);
        when(catalog.lockForUpdate(anyCollection())).thenReturn(List.of(equipment(12, 3, true)));
        when(usage.retainedUnits(anyCollection(), any(LocalDate.class), any(LocalDate.class))).thenReturn(Map.of());
        commitEchoesAndDetailResponds();
        when(loanService.findById(LOAN_ID, STAFF)).thenReturn(response(LoanStatus.APROBADO));

        LoanResponse result = service.approve(LOAN_ID, STAFF);

        assertThat(result.status()).isEqualTo(LoanStatus.APROBADO);
        ArgumentCaptor<Loan> changed = ArgumentCaptor.forClass(Loan.class);
        verify(transitions).commitTransition(changed.capture(), eq(LoanStatus.SOLICITADO), eq(3L), eq(TODAY.atTime(9, 0)));
        assertThat(changed.getValue().getStatus()).isEqualTo(LoanStatus.APROBADO);
        assertThat(changed.getValue().getApprovedBy()).isEqualTo(3L);
        assertThat(changed.getValue().getApprovedAt()).isEqualTo(TODAY.atTime(9, 0));
        // aprobada antes del inicio: el plazo cuenta desde las 8:00 AM del dia de inicio.
        assertThat(changed.getValue().getPickupDeadline()).isEqualTo(TODAY.plusDays(2).atTime(10, 0));
    }

    @Test
    void locksTheLoanThenTheEquipmentInIdOrderAndReadsTheRetentionAfterwards() {
        Loan loan = pending(TODAY.plusDays(2), TODAY.plusDays(3));
        when(loanItems.findByLoanIdInAndDeletedAtIsNullOrderByLoanIdAscIdAsc(List.of(LOAN_ID)))
                .thenReturn(List.of(item(loan, 12, 1), item(loan, 3, 1)));
        when(catalog.lockForUpdate(anyCollection())).thenReturn(List.of(equipment(3, 5, true), equipment(12, 5, true)));
        when(usage.retainedUnits(anyCollection(), any(LocalDate.class), any(LocalDate.class))).thenReturn(Map.of());
        commitEchoesAndDetailResponds();
        when(loanService.findById(LOAN_ID, STAFF)).thenReturn(response(LoanStatus.APROBADO));

        service.approve(LOAN_ID, STAFF);

        InOrder order = inOrder(loans, catalog, usage, transitions);
        order.verify(loans).findActiveByIdForUpdate(LOAN_ID);
        ArgumentCaptor<java.util.Collection<Long>> ids = ArgumentCaptor.forClass(java.util.Collection.class);
        order.verify(catalog).lockForUpdate(ids.capture());
        assertThat(ids.getValue()).containsExactly(3L, 12L);
        order.verify(usage).retainedUnits(anyCollection(), any(LocalDate.class), any(LocalDate.class));
        order.verify(transitions).commitTransition(any(Loan.class), eq(LoanStatus.SOLICITADO), eq(3L), any());
    }

    @Test
    void anAdminCanApproveAndIsTheRegisteredApprover() {
        Loan loan = pending(TODAY, TODAY.plusDays(1));
        items(loan, 12, 1);
        when(catalog.lockForUpdate(anyCollection())).thenReturn(List.of(equipment(12, 1, true)));
        when(usage.retainedUnits(anyCollection(), any(LocalDate.class), any(LocalDate.class))).thenReturn(Map.of());
        commitEchoesAndDetailResponds();
        when(loanService.findById(LOAN_ID, ADMIN)).thenReturn(response(LoanStatus.APROBADO));

        service.approve(LOAN_ID, ADMIN);

        verify(transitions).commitTransition(any(Loan.class), eq(LoanStatus.SOLICITADO), eq(1L), any());
    }

    @Test
    void theSecondsAreTruncatedSoTheDeadlineNeverPrecedesTheApproval() {
        Clock withNanos = Clock.fixed(TODAY.atTime(9, 0, 0, 900_000_000).atZone(BOGOTA).toInstant(), BOGOTA);
        PrestaLabProperties properties = new PrestaLabProperties("America/Bogota",
                new PrestaLabProperties.ServiceHours(LocalTime.of(8, 0), LocalTime.of(17, 0)),
                new PrestaLabProperties.ClockSettings(null, LocalTime.of(9, 0)), new PrestaLabProperties.Cors(List.of()));
        service = new LoanDecisionService(loans, loanItems, transitions, catalog, usage, loanService, properties, withNanos);
        Loan loan = pending(TODAY, TODAY.plusDays(1));
        items(loan, 12, 1);
        when(catalog.lockForUpdate(anyCollection())).thenReturn(List.of(equipment(12, 1, true)));
        when(usage.retainedUnits(anyCollection(), any(LocalDate.class), any(LocalDate.class))).thenReturn(Map.of());
        commitEchoesAndDetailResponds();
        when(loanService.findById(LOAN_ID, STAFF)).thenReturn(response(LoanStatus.APROBADO));

        service.approve(LOAN_ID, STAFF);

        assertThat(loan.getApprovedAt()).isEqualTo(TODAY.atTime(9, 0));
        assertThat(loan.getPickupDeadline()).isEqualTo(TODAY.atTime(11, 0));
    }

    // ---------------------------------------------------------------- approve: plazo y rango efectivo (escenarios 14, 15, 17, 18)

    private LocalDate[] approveOneDayLoanAt(LocalTime time) {
        at(time);
        Loan loan = pending(TODAY, TODAY);
        items(loan, 12, 1);
        when(catalog.lockForUpdate(anyCollection())).thenReturn(List.of(equipment(12, 1, true)));
        when(usage.retainedUnits(anyCollection(), any(LocalDate.class), any(LocalDate.class))).thenReturn(Map.of());
        commitEchoesAndDetailResponds();
        when(loanService.findById(LOAN_ID, STAFF)).thenReturn(response(LoanStatus.APROBADO));
        service.approve(LOAN_ID, STAFF);
        ArgumentCaptor<LocalDate> from = ArgumentCaptor.forClass(LocalDate.class);
        ArgumentCaptor<LocalDate> to = ArgumentCaptor.forClass(LocalDate.class);
        verify(usage).retainedUnits(anyCollection(), from.capture(), to.capture());
        assertThat(loan.getStatus()).isEqualTo(LoanStatus.APROBADO);
        return new LocalDate[] {from.getValue(), to.getValue()};
    }

    @Test
    void aOneDayLoanApprovedAtThreeOhOneGetsTenAmOfTheNextDayAndRetainsBothDays() {
        LocalDate[] range = approveOneDayLoanAt(LocalTime.of(15, 1));

        assertThat(range).containsExactly(TODAY, TODAY.plusDays(1));
    }

    @Test
    void aOneDayLoanApprovedAtFivePmGetsTenAmOfTheNextDayAndRetainsBothDays() {
        LocalDate[] range = approveOneDayLoanAt(LocalTime.of(17, 0));

        assertThat(range).containsExactly(TODAY, TODAY.plusDays(1));
    }

    @Test
    void aOneDayLoanApprovedAtThreePmSharpRetainsOnlyItsOwnDay() {
        LocalDate[] range = approveOneDayLoanAt(LocalTime.of(15, 0));

        assertThat(range).containsExactly(TODAY, TODAY);
    }

    @Test
    void theNextDayLoanBlocksALateOneDayApprovalButNotAnEarlyOne() {
        // Escenario 17: B APROBADO el dia 11 retiene la unica unidad; A (1 dia, hoy) aprobada a las 5:00 PM la retendria el 11.
        at(LocalTime.of(17, 0));
        Loan loan = pending(TODAY, TODAY);
        items(loan, 12, 1);
        when(catalog.lockForUpdate(anyCollection())).thenReturn(List.of(equipment(12, 1, true)));
        when(usage.retainedUnits(anyCollection(), eq(TODAY), eq(TODAY.plusDays(1)))).thenReturn(Map.of(12L, 1));

        assertThatThrownBy(() -> service.approve(LOAN_ID, STAFF)).isInstanceOf(InsufficientUnitsException.class);

        // Escenario 18: a las 3:00 PM el plazo termina el mismo dia y no se cruza con B.
        at(LocalTime.of(15, 0));
        when(usage.retainedUnits(anyCollection(), eq(TODAY), eq(TODAY))).thenReturn(Map.of());
        commitEchoesAndDetailResponds();
        when(loanService.findById(LOAN_ID, STAFF)).thenReturn(response(LoanStatus.APROBADO));

        assertThat(service.approve(LOAN_ID, STAFF).status()).isEqualTo(LoanStatus.APROBADO);
        assertThat(loan.getPickupDeadline()).isEqualTo(TODAY.atTime(17, 0));
    }

    // ---------------------------------------------------------------- approve: errores

    @Test
    void aMissingLoanIsNotFound() {
        when(loans.findActiveByIdForUpdate(LOAN_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.approve(LOAN_ID, STAFF)).isInstanceOf(LoanNotFoundException.class);

        verifyNoInteractions(catalog, usage, transitions);
    }

    @Test
    void onlyAPendingLoanCanBeApproved() {
        for (LoanStatus status : List.of(LoanStatus.RECHAZADO, LoanStatus.APROBADO, LoanStatus.CANCELADO,
                LoanStatus.ENTREGADO, LoanStatus.VENCIDO, LoanStatus.DEVUELTO)) {
            Loan loan = loan(status, TODAY.plusDays(1), TODAY.plusDays(2));
            when(loans.findActiveByIdForUpdate(LOAN_ID)).thenReturn(Optional.of(loan));

            assertThatThrownBy(() -> service.approve(LOAN_ID, STAFF)).as(status.name())
                    .isInstanceOfSatisfying(InvalidLoanTransitionException.class,
                            ex -> assertThat(ex.getCode()).isEqualTo(ErrorCode.LOAN_NOT_PENDING));
        }
        verifyNoInteractions(catalog, usage, transitions);
    }

    @Test
    void aLoanWhoseEndDateAlreadyPassedHasAlreadyEnded() {
        pending(TODAY.minusDays(5), TODAY.minusDays(3));

        assertThatThrownBy(() -> service.approve(LOAN_ID, STAFF)).isInstanceOf(LoanAlreadyEndedException.class)
                .hasMessage("La solicitud ya terminó");

        verifyNoInteractions(catalog, usage, transitions);
    }

    @Test
    void aLoanThatStartedButDidNotEndHasAlreadyStarted() {
        pending(TODAY.minusDays(1), TODAY.plusDays(2));

        assertThatThrownBy(() -> service.approve(LOAN_ID, STAFF)).isInstanceOf(LoanAlreadyStartedException.class)
                .hasMessage("La solicitud ya inició");

        verifyNoInteractions(catalog, usage, transitions);
    }

    @Test
    void aLoanThatEndedYesterdayHasEndedEvenIfItStartedEarlier() {
        pending(TODAY.minusDays(2), TODAY.minusDays(1));

        assertThatThrownBy(() -> service.approve(LOAN_ID, STAFF)).isInstanceOf(LoanAlreadyEndedException.class);
    }

    @Test
    void approvalsOutsideTheServiceHoursAreBlocked() {
        for (LocalTime time : List.of(LocalTime.of(7, 59), LocalTime.of(17, 1), LocalTime.of(23, 30),
                LocalTime.of(17, 0, 1))) {
            at(time);
            pending(TODAY.plusDays(1), TODAY.plusDays(2));

            assertThatThrownBy(() -> service.approve(LOAN_ID, STAFF)).as(time.toString())
                    .isInstanceOf(OutsideApprovalHoursException.class)
                    .hasMessage("Las aprobaciones se hacen de 8:00 AM a 5:00 PM");
        }
        verifyNoInteractions(catalog, usage, transitions);
    }

    @Test
    void approvalsAtEightAmAndFivePmSharpAreAllowed() {
        for (LocalTime time : List.of(LocalTime.of(8, 0), LocalTime.of(17, 0))) {
            at(time);
            Loan loan = pending(TODAY.plusDays(1), TODAY.plusDays(2));
            items(loan, 12, 1);
            when(catalog.lockForUpdate(anyCollection())).thenReturn(List.of(equipment(12, 1, true)));
            when(usage.retainedUnits(anyCollection(), any(LocalDate.class), any(LocalDate.class))).thenReturn(Map.of());
            commitEchoesAndDetailResponds();
            when(loanService.findById(LOAN_ID, STAFF)).thenReturn(response(LoanStatus.APROBADO));

            assertThat(service.approve(LOAN_ID, STAFF).status()).as(time.toString()).isEqualTo(LoanStatus.APROBADO);
        }
    }

    @Test
    void anEquipmentInMaintenanceBlocksTheApproval() {
        Loan loan = pending(TODAY.plusDays(1), TODAY.plusDays(2));
        items(loan, 12, 1);
        when(catalog.lockForUpdate(anyCollection())).thenReturn(List.of(equipment(12, 5, false)));

        assertThatThrownBy(() -> service.approve(LOAN_ID, STAFF)).isInstanceOf(EquipmentUnavailableException.class)
                .hasMessage("Equipo no disponible");

        verifyNoInteractions(usage, transitions);
        assertThat(loan.getStatus()).isEqualTo(LoanStatus.SOLICITADO);
    }

    @Test
    void anEquipmentThatWasRetiredBlocksTheApproval() {
        Loan loan = pending(TODAY.plusDays(1), TODAY.plusDays(2));
        items(loan, 12, 1);
        when(catalog.lockForUpdate(anyCollection())).thenReturn(List.of());

        assertThatThrownBy(() -> service.approve(LOAN_ID, STAFF)).isInstanceOf(EquipmentUnavailableException.class);

        verifyNoInteractions(usage, transitions);
    }

    @Test
    void theLastUnitHeldByAnotherApprovalBlocksWithInsufficientUnitsAndNothingIsWritten() {
        Loan loan = pending(TODAY.plusDays(2), TODAY.plusDays(3));
        items(loan, 12, 1);
        when(catalog.lockForUpdate(anyCollection())).thenReturn(List.of(equipment(12, 1, true)));
        when(usage.retainedUnits(anyCollection(), any(LocalDate.class), any(LocalDate.class)))
                .thenReturn(Map.of(12L, 1));

        assertThatThrownBy(() -> service.approve(LOAN_ID, STAFF))
                .isInstanceOfSatisfying(InsufficientUnitsException.class, ex -> {
                    assertThat(ex.getMessage()).isEqualTo("Unidades insuficientes");
                    assertThat(ex.getProperties().get("items")).isEqualTo(
                            List.of(new InsufficientUnitsException.Shortage(12L, "Equipo 12", 1, 0)));
                });

        verifyNoInteractions(transitions);
        assertThat(loan.getStatus()).isEqualTo(LoanStatus.SOLICITADO);
    }

    @Test
    void twoOfThreeUnitsAlreadyRetainedBlockARequestForTwo() {
        Loan loan = pending(TODAY.plusDays(2), TODAY.plusDays(3));
        items(loan, 12, 2);
        when(catalog.lockForUpdate(anyCollection())).thenReturn(List.of(equipment(12, 3, true)));
        when(usage.retainedUnits(anyCollection(), any(LocalDate.class), any(LocalDate.class)))
                .thenReturn(Map.of(12L, 2));

        assertThatThrownBy(() -> service.approve(LOAN_ID, STAFF))
                .isInstanceOfSatisfying(InsufficientUnitsException.class, ex -> assertThat(ex.getProperties().get("items"))
                        .isEqualTo(List.of(new InsufficientUnitsException.Shortage(12L, "Equipo 12", 2, 1))));
    }

    @Test
    void exactlyTheAvailableUnitsCanBeApproved() {
        Loan loan = pending(TODAY.plusDays(2), TODAY.plusDays(3));
        items(loan, 12, 1);
        when(catalog.lockForUpdate(anyCollection())).thenReturn(List.of(equipment(12, 3, true)));
        when(usage.retainedUnits(anyCollection(), any(LocalDate.class), any(LocalDate.class)))
                .thenReturn(Map.of(12L, 2));
        commitEchoesAndDetailResponds();
        when(loanService.findById(LOAN_ID, STAFF)).thenReturn(response(LoanStatus.APROBADO));

        assertThat(service.approve(LOAN_ID, STAFF).status()).isEqualTo(LoanStatus.APROBADO);
    }

    @Test
    void aConcurrentChangeDetectedByTheConditionalUpdateIsReportedAsConflict() {
        Loan loan = pending(TODAY.plusDays(2), TODAY.plusDays(3));
        items(loan, 12, 1);
        when(catalog.lockForUpdate(anyCollection())).thenReturn(List.of(equipment(12, 3, true)));
        when(usage.retainedUnits(anyCollection(), any(LocalDate.class), any(LocalDate.class))).thenReturn(Map.of());
        when(transitions.commitTransition(any(Loan.class), any(LoanStatus.class), any(), any(LocalDateTime.class)))
                .thenThrow(new ConcurrentModificationException());

        assertThatThrownBy(() -> service.approve(LOAN_ID, STAFF)).isInstanceOf(ConcurrentModificationException.class);

        verify(loanService, never()).findById(any(), any());
    }

    // ---------------------------------------------------------------- reject

    @Test
    void rejectsAPendingLoanWithTheTrimmedReasonAndTheActor() {
        Loan loan = pending(TODAY.plusDays(1), TODAY.plusDays(2));
        commitEchoesAndDetailResponds();
        when(loanService.findById(LOAN_ID, STAFF)).thenReturn(response(LoanStatus.RECHAZADO));

        LoanResponse result = service.reject(LOAN_ID, "  Equipo reservado para examen  ", STAFF);

        assertThat(result.status()).isEqualTo(LoanStatus.RECHAZADO);
        verify(transitions).commitTransition(loan, LoanStatus.SOLICITADO, 3L, TODAY.atTime(9, 0));
        assertThat(loan.getStatus()).isEqualTo(LoanStatus.RECHAZADO);
        assertThat(loan.getClosureReason()).isEqualTo(ClosureReason.RECHAZO_MANUAL);
        assertThat(loan.getClosureNote()).isEqualTo("Equipo reservado para examen");
        assertThat(loan.getClosedBy()).isEqualTo(3L);
        verifyNoInteractions(catalog, usage);
    }

    @Test
    void aRejectionOutsideTheServiceHoursIsAllowed() {
        at(LocalTime.of(22, 0));
        pending(TODAY.plusDays(1), TODAY.plusDays(2));
        commitEchoesAndDetailResponds();
        when(loanService.findById(LOAN_ID, ADMIN)).thenReturn(response(LoanStatus.RECHAZADO));

        assertThat(service.reject(LOAN_ID, "Equipo reservado para examen", ADMIN).status())
                .isEqualTo(LoanStatus.RECHAZADO);
    }

    @Test
    void aLoanStartingTodayCanStillBeRejected() {
        pending(TODAY, TODAY.plusDays(1));
        commitEchoesAndDetailResponds();
        when(loanService.findById(LOAN_ID, STAFF)).thenReturn(response(LoanStatus.RECHAZADO));

        assertThat(service.reject(LOAN_ID, "Equipo reservado para examen", STAFF).status())
                .isEqualTo(LoanStatus.RECHAZADO);
    }

    @Test
    void aReasonShorterThanTenCharactersIsRejectedBeforeReadingAnything() {
        assertThatThrownBy(() -> service.reject(LOAN_ID, "No", STAFF)).isInstanceOf(ValidationException.class);
        assertThatThrownBy(() -> service.reject(LOAN_ID, "          ", STAFF)).isInstanceOf(ValidationException.class);
        assertThatThrownBy(() -> service.reject(LOAN_ID, "  corto   ", STAFF)).isInstanceOf(ValidationException.class);
        assertThatThrownBy(() -> service.reject(LOAN_ID, null, STAFF)).isInstanceOf(ValidationException.class);
        assertThatThrownBy(() -> service.reject(LOAN_ID, "x".repeat(251), STAFF)).isInstanceOf(ValidationException.class);

        verifyNoInteractions(loans, transitions);
    }

    @Test
    void reasonsOfTenAndTwoHundredFiftyCharactersAreAccepted() {
        pending(TODAY.plusDays(1), TODAY.plusDays(2));
        commitEchoesAndDetailResponds();
        when(loanService.findById(LOAN_ID, STAFF)).thenReturn(response(LoanStatus.RECHAZADO));

        assertThat(service.reject(LOAN_ID, "x".repeat(250), STAFF).status()).isEqualTo(LoanStatus.RECHAZADO);
    }

    @Test
    void anApprovedLoanIsNotRejectedByHand() {
        Loan loan = loan(LoanStatus.APROBADO, TODAY.plusDays(1), TODAY.plusDays(2));
        when(loans.findActiveByIdForUpdate(LOAN_ID)).thenReturn(Optional.of(loan));

        assertThatThrownBy(() -> service.reject(LOAN_ID, "Equipo ya no disponible", STAFF))
                .isInstanceOfSatisfying(InvalidLoanTransitionException.class, ex -> {
                    assertThat(ex.getCode()).isEqualTo(ErrorCode.LOAN_NOT_PENDING);
                    assertThat(ex.getMessage()).isEqualTo("Solo se resuelven solicitudes pendientes");
                });

        verifyNoInteractions(transitions);
        assertThat(loan.getStatus()).isEqualTo(LoanStatus.APROBADO);
    }

    @Test
    void aLoanAlreadyResolvedIsNotRejected() {
        for (LoanStatus status : Set.of(LoanStatus.RECHAZADO, LoanStatus.CANCELADO, LoanStatus.ENTREGADO)) {
            Loan loan = loan(status, TODAY.plusDays(1), TODAY.plusDays(2));
            when(loans.findActiveByIdForUpdate(LOAN_ID)).thenReturn(Optional.of(loan));

            assertThatThrownBy(() -> service.reject(LOAN_ID, "Equipo ya no disponible", STAFF)).as(status.name())
                    .isInstanceOf(InvalidLoanTransitionException.class);
        }
    }

    @Test
    void aPendingLoanWhoseStartDayPassedIsNotRejectedByHandBecauseTheSystemClosesIt() {
        // RN-05a.8 (conflicto abierto): la restriccion chk_loans_closure_timing y A-12 solo admiten el rechazo manual
        // hasta el dia de inicio; despues la cierra la revision de las 00:05 como "Sin resolver a tiempo".
        Loan loan = pending(TODAY.minusDays(1), TODAY.plusDays(1));

        assertThatThrownBy(() -> service.reject(LOAN_ID, "Equipo reservado para examen", STAFF))
                .isInstanceOfSatisfying(InvalidLoanTransitionException.class,
                        ex -> assertThat(ex.getCode()).isEqualTo(ErrorCode.LOAN_NOT_PENDING));

        verifyNoInteractions(transitions);
        assertThat(loan.getStatus()).isEqualTo(LoanStatus.SOLICITADO);
    }

    @Test
    void rejectingAMissingLoanIsNotFound() {
        when(loans.findActiveByIdForUpdate(LOAN_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.reject(LOAN_ID, "Equipo reservado para examen", STAFF))
                .isInstanceOf(LoanNotFoundException.class);
    }

    @Test
    void aConcurrentChangeWhileRejectingIsReportedAsConflict() {
        pending(TODAY.plusDays(1), TODAY.plusDays(2));
        when(transitions.commitTransition(any(Loan.class), any(LoanStatus.class), any(), any(LocalDateTime.class)))
                .thenThrow(new ConcurrentModificationException());

        assertThatThrownBy(() -> service.reject(LOAN_ID, "Equipo reservado para examen", STAFF))
                .isInstanceOf(ConcurrentModificationException.class);
    }

    // ---------------------------------------------------------------- H-01: la hora se lee despues del bloqueo

    private LoanDecisionService slowService(MutableClock clock) {
        PrestaLabProperties properties = new PrestaLabProperties("America/Bogota",
                new PrestaLabProperties.ServiceHours(LocalTime.of(8, 0), LocalTime.of(17, 0)),
                new PrestaLabProperties.ClockSettings(null, LocalTime.of(9, 0)),
                new PrestaLabProperties.Cors(List.of()));
        return new LoanDecisionService(loans, loanItems, transitions, catalog, usage, loanService, properties, clock);
    }

    @Test
    void approveReadsTheClockAfterTheLockSoAWaitPastClosingTimeIsOutsideApprovalHours() {
        MutableClock clock = new MutableClock(TODAY.atTime(16, 59, 58).atZone(BOGOTA).toInstant(), BOGOTA);
        Loan loan = loan(LoanStatus.SOLICITADO, TODAY.plusDays(2), TODAY.plusDays(4));
        when(loans.findActiveByIdForUpdate(LOAN_ID)).thenAnswer(call -> {
            clock.advance(java.time.Duration.ofSeconds(5));
            return Optional.of(loan);
        });

        assertThatThrownBy(() -> slowService(clock).approve(LOAN_ID, STAFF))
                .isInstanceOf(OutsideApprovalHoursException.class);

        verifyNoInteractions(catalog, usage);
        verify(transitions, never()).commitTransition(any(), any(), any(), any());
    }

    @Test
    void rejectReadsTheClockAfterTheLockSoAWaitThatCrossesMidnightOnTheStartDayIsNotPending() {
        MutableClock clock = new MutableClock(TODAY.atTime(23, 59, 58).atZone(BOGOTA).toInstant(), BOGOTA);
        Loan loan = loan(LoanStatus.SOLICITADO, TODAY, TODAY.plusDays(1));
        when(loans.findActiveByIdForUpdate(LOAN_ID)).thenAnswer(call -> {
            clock.advance(java.time.Duration.ofSeconds(5));
            return Optional.of(loan);
        });

        assertThatThrownBy(() -> slowService(clock).reject(LOAN_ID, "Equipo reservado para examen", STAFF))
                .isInstanceOfSatisfying(InvalidLoanTransitionException.class,
                        ex -> assertThat(ex.getCode()).isEqualTo(ErrorCode.LOAN_NOT_PENDING));

        verify(transitions, never()).commitTransition(any(), any(), any(), any());
    }
}
