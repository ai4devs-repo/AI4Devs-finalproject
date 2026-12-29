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
import co.prestalab.loans.domain.LoanStatus;
import co.prestalab.loans.dto.LoanResponse;
import co.prestalab.loans.entity.Loan;
import co.prestalab.loans.entity.LoanItem;
import co.prestalab.loans.exception.InsufficientUnitsException;
import co.prestalab.loans.exception.InvalidLoanTransitionException;
import co.prestalab.loans.exception.LoanNotFoundException;
import co.prestalab.loans.exception.LoanNotStartedException;
import co.prestalab.loans.exception.ServiceNotStartedException;
import co.prestalab.loans.repository.LoanItemRepository;
import co.prestalab.loans.repository.LoanRepository;
import co.prestalab.shared.config.PrestaLabProperties;
import co.prestalab.shared.exception.ConcurrentModificationException;
import co.prestalab.shared.exception.ErrorCode;
import co.prestalab.shared.security.AuthenticatedUser;
import co.prestalab.shared.security.Role;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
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

/** HU-05b: registrar la entrega. Hoy es el 10 de noviembre de 2026; el reloj de cada prueba se fija con {@link #at}. */
@ExtendWith(MockitoExtension.class)
class LoanDeliveryServiceTest {

    private static final ZoneId BOGOTA = ZoneId.of("America/Bogota");
    private static final LocalDate TODAY = LocalDate.of(2026, 11, 10);
    private static final long LOAN_ID = 154L;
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
    private LoanService loanService;

    private LoanDeliveryService service;

    @BeforeEach
    void setUp() {
        at(TODAY.atTime(8, 30));
    }

    private void at(LocalDateTime local) {
        Clock clock = Clock.fixed(local.atZone(BOGOTA).toInstant(), BOGOTA);
        PrestaLabProperties properties = new PrestaLabProperties("America/Bogota",
                new PrestaLabProperties.ServiceHours(LocalTime.of(8, 0), LocalTime.of(17, 0)),
                new PrestaLabProperties.ClockSettings(null, LocalTime.of(9, 0)),
                new PrestaLabProperties.Cors(List.of()));
        service = new LoanDeliveryService(loans, loanItems, transitions, catalog, loanService, properties, clock);
    }

    private static Loan approved(LocalDate start, LocalDate end, LocalDateTime approvedAt, LocalDateTime deadline) {
        Loan loan = Loan.request(15L, start, end);
        ReflectionTestUtils.setField(loan, "id", LOAN_ID);
        loan.approve(3L, approvedAt, deadline);
        return loan;
    }

    /** APROBADO del 10 al 12 de noviembre, aprobado dias antes, con plazo hasta las 10:00 AM de hoy. */
    private Loan stored(Loan loan) {
        when(loans.findActiveByIdForUpdate(LOAN_ID)).thenReturn(Optional.of(loan));
        return loan;
    }

    private Loan approvedEarlier() {
        return stored(approved(TODAY, TODAY.plusDays(2), TODAY.minusDays(3).atTime(9, 0), TODAY.atTime(10, 0)));
    }

    private void items(long equipmentId, int quantity) {
        Loan owner = Loan.request(15L, TODAY, TODAY);
        ReflectionTestUtils.setField(owner, "id", LOAN_ID);
        LoanItem item = LoanItem.of(owner, equipmentId, quantity);
        ReflectionTestUtils.setField(item, "loanId", LOAN_ID);
        when(loanItems.findByLoanIdInAndDeletedAtIsNullOrderByLoanIdAscIdAsc(List.of(LOAN_ID))).thenReturn(List.of(item));
    }

    private static EquipmentSnapshot equipment(long id, int units) {
        return new EquipmentSnapshot(id, "EQ-" + id, "Equipo " + id, units, true);
    }

    private static LoanResponse response() {
        return new LoanResponse(LOAN_ID, LoanStatus.ENTREGADO, null, null, null, "Ana Pérez", List.of(), null, null,
                null, null, null, null, null, List.of(), null);
    }

    private void commitAndRespond(AuthenticatedUser actor) {
        when(transitions.commitTransition(any(Loan.class), any(LoanStatus.class), any(), any(LocalDateTime.class)))
                .thenAnswer(call -> call.getArgument(0));
        when(loanService.findById(LOAN_ID, actor)).thenReturn(response());
    }

    // ---------------------------------------------------------------- camino feliz

    @Test
    void deliversAnApprovedLoanRecordingWhoAndWhen() {
        approvedEarlier();
        items(12, 2);
        when(catalog.lockForUpdate(anyCollection())).thenReturn(List.of(equipment(12, 5)));
        commitAndRespond(STAFF);

        LoanResponse result = service.deliver(LOAN_ID, STAFF);

        assertThat(result.status()).isEqualTo(LoanStatus.ENTREGADO);
        ArgumentCaptor<Loan> changed = ArgumentCaptor.forClass(Loan.class);
        verify(transitions).commitTransition(changed.capture(), eq(LoanStatus.APROBADO), eq(3L), eq(TODAY.atTime(8, 30)));
        assertThat(changed.getValue().getStatus()).isEqualTo(LoanStatus.ENTREGADO);
        assertThat(changed.getValue().getDeliveredBy()).isEqualTo(3L);
        assertThat(changed.getValue().getDeliveredAt()).isEqualTo(TODAY.atTime(8, 30));
    }

    @Test
    void anAdminCanDeliverAndIsTheRegisteredDeliverer() {
        approvedEarlier();
        items(12, 1);
        when(catalog.lockForUpdate(anyCollection())).thenReturn(List.of(equipment(12, 1)));
        commitAndRespond(ADMIN);

        service.deliver(LOAN_ID, ADMIN);

        verify(transitions).commitTransition(any(Loan.class), eq(LoanStatus.APROBADO), eq(1L), any());
    }

    @Test
    void deliversAtTheLastSecondBeforeThePickupDeadline() {
        at(TODAY.atTime(9, 59, 59));
        approvedEarlier();
        items(12, 1);
        when(catalog.lockForUpdate(anyCollection())).thenReturn(List.of(equipment(12, 1)));
        commitAndRespond(STAFF);

        service.deliver(LOAN_ID, STAFF);

        verify(transitions).commitTransition(any(Loan.class), eq(LoanStatus.APROBADO), eq(3L),
                eq(TODAY.atTime(9, 59, 59)));
    }

    @Test
    void deliversOnTheNextDayInsideAPickupDeadlineThatCrossesMidnight() {
        // Escenario 11: 1 dia (10 de noviembre) aprobado a las 5:00 PM, plazo hasta las 10:00 AM del 11.
        at(TODAY.plusDays(1).atTime(8, 30));
        stored(approved(TODAY, TODAY, TODAY.atTime(17, 0), TODAY.plusDays(1).atTime(10, 0)));
        items(12, 1);
        when(catalog.lockForUpdate(anyCollection())).thenReturn(List.of(equipment(12, 1)));
        commitAndRespond(STAFF);

        service.deliver(LOAN_ID, STAFF);

        ArgumentCaptor<Loan> changed = ArgumentCaptor.forClass(Loan.class);
        verify(transitions).commitTransition(changed.capture(), eq(LoanStatus.APROBADO), eq(3L),
                eq(TODAY.plusDays(1).atTime(8, 30)));
        assertThat(changed.getValue().getDeliveredAt().toLocalDate()).isEqualTo(TODAY.plusDays(1));
    }

    @Test
    void locksTheLoanThenTheEquipmentInIdOrderBeforeWriting() {
        approvedEarlier();
        Loan owner = Loan.request(15L, TODAY, TODAY);
        ReflectionTestUtils.setField(owner, "id", LOAN_ID);
        LoanItem first = LoanItem.of(owner, 12L, 1);
        LoanItem second = LoanItem.of(owner, 3L, 1);
        when(loanItems.findByLoanIdInAndDeletedAtIsNullOrderByLoanIdAscIdAsc(List.of(LOAN_ID)))
                .thenReturn(List.of(first, second));
        when(catalog.lockForUpdate(anyCollection())).thenReturn(List.of(equipment(3, 2), equipment(12, 2)));
        commitAndRespond(STAFF);

        service.deliver(LOAN_ID, STAFF);

        InOrder order = inOrder(loans, catalog, transitions);
        order.verify(loans).findActiveByIdForUpdate(LOAN_ID);
        ArgumentCaptor<java.util.Collection<Long>> ids = ArgumentCaptor.forClass(java.util.Collection.class);
        order.verify(catalog).lockForUpdate(ids.capture());
        assertThat(ids.getValue()).containsExactly(3L, 12L);
        order.verify(transitions).commitTransition(any(Loan.class), eq(LoanStatus.APROBADO), eq(3L), any());
    }

    // ---------------------------------------------------------------- errores

    @Test
    void anUnknownLoanIsNotFound() {
        when(loans.findActiveByIdForUpdate(LOAN_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.deliver(LOAN_ID, STAFF)).isInstanceOf(LoanNotFoundException.class);
        verifyNoInteractions(transitions, catalog);
    }

    @Test
    void aPendingLoanIsNotDelivered() {
        Loan pending = Loan.request(15L, TODAY, TODAY.plusDays(2));
        ReflectionTestUtils.setField(pending, "id", LOAN_ID);
        stored(pending);

        assertThatThrownBy(() -> service.deliver(LOAN_ID, STAFF)).isInstanceOf(InvalidLoanTransitionException.class)
                .hasMessageContaining("Solo se entregan préstamos aprobados")
                .extracting("code").isEqualTo(ErrorCode.LOAN_NOT_APPROVED);
        verifyNoInteractions(transitions, catalog);
    }

    @Test
    void anAlreadyDeliveredLoanIsNotDeliveredAgain() {
        Loan delivered = approved(TODAY, TODAY.plusDays(2), TODAY.minusDays(1).atTime(9, 0), TODAY.atTime(10, 0));
        delivered.deliver(3L, TODAY.atTime(8, 15));
        stored(delivered);

        assertThatThrownBy(() -> service.deliver(LOAN_ID, STAFF)).isInstanceOf(InvalidLoanTransitionException.class)
                .extracting("code").isEqualTo(ErrorCode.LOAN_NOT_APPROVED);
        verify(transitions, never()).commitTransition(any(), any(), any(), any());
    }

    @Test
    void anApprovedLoanWhoseDeadlineExpiredIsNotDeliveredEvenIfTheJobHasNotClosedIt() {
        // Escenario 5: a las 10:00 AM el plazo (hasta las 10:00 AM) ya vencio.
        at(TODAY.atTime(10, 0));
        approvedEarlier();

        assertThatThrownBy(() -> service.deliver(LOAN_ID, STAFF)).isInstanceOf(InvalidLoanTransitionException.class)
                .extracting("code").isEqualTo(ErrorCode.LOAN_NOT_APPROVED);
        verifyNoInteractions(transitions, catalog);
    }

    @Test
    void beforeTheStartDayItIsNotStarted() {
        at(TODAY.minusDays(5).atTime(9, 0));
        approvedEarlier();

        assertThatThrownBy(() -> service.deliver(LOAN_ID, STAFF)).isInstanceOf(LoanNotStartedException.class)
                .hasMessageContaining("El préstamo aún no inicia");
        verifyNoInteractions(transitions, catalog);
    }

    @Test
    void at759TheServiceHasNotStarted() {
        at(TODAY.atTime(7, 59));
        approvedEarlier();

        assertThatThrownBy(() -> service.deliver(LOAN_ID, STAFF)).isInstanceOf(ServiceNotStartedException.class)
                .hasMessageContaining("El servicio inicia a las 8:00 AM");
        verifyNoInteractions(transitions, catalog);
    }

    @Test
    void afterClosingTimeWithinTheDeadlineUsesTheServiceMessageProvisionalP_E2_4() {
        // 1 dia aprobado a las 4:30 PM: plazo hasta las 10:00 AM del dia siguiente; a las 5:01 PM no hay servicio.
        at(TODAY.atTime(17, 1));
        stored(approved(TODAY, TODAY, TODAY.atTime(16, 30), TODAY.plusDays(1).atTime(10, 0)));

        assertThatThrownBy(() -> service.deliver(LOAN_ID, STAFF)).isInstanceOf(ServiceNotStartedException.class);
        verifyNoInteractions(transitions, catalog);
    }

    @Test
    void deliversAtExactlyFivePm() {
        at(TODAY.atTime(17, 0));
        stored(approved(TODAY, TODAY, TODAY.atTime(16, 30), TODAY.plusDays(1).atTime(10, 0)));
        items(12, 1);
        when(catalog.lockForUpdate(anyCollection())).thenReturn(List.of(equipment(12, 1)));
        commitAndRespond(STAFF);

        service.deliver(LOAN_ID, STAFF);

        verify(transitions).commitTransition(any(Loan.class), eq(LoanStatus.APROBADO), eq(3L), eq(TODAY.atTime(17, 0)));
    }

    @Test
    void blocksWhenTheCurrentTotalDoesNotCoverTheQuantity() {
        // Escenario 12: 2 unidades prestadas y el total del equipo bajo a 1.
        approvedEarlier();
        items(12, 2);
        when(catalog.lockForUpdate(anyCollection())).thenReturn(List.of(equipment(12, 1)));

        assertThatThrownBy(() -> service.deliver(LOAN_ID, STAFF)).isInstanceOfSatisfying(
                InsufficientUnitsException.class, e -> assertThat(e.getCode()).isEqualTo(ErrorCode.INSUFFICIENT_UNITS));
        verify(transitions, never()).commitTransition(any(), any(), any(), any());
    }

    @Test
    void propagatesTheConcurrentModificationOfTheConditionalUpdate() {
        approvedEarlier();
        items(12, 1);
        when(catalog.lockForUpdate(anyCollection())).thenReturn(List.of(equipment(12, 1)));
        when(transitions.commitTransition(any(Loan.class), any(LoanStatus.class), any(), any(LocalDateTime.class)))
                .thenThrow(new ConcurrentModificationException());

        assertThatThrownBy(() -> service.deliver(LOAN_ID, STAFF)).isInstanceOf(ConcurrentModificationException.class);
        verify(loanService, never()).findById(any(), any());
    }

    // ---------------------------------------------------------------- H-01: la hora se lee despues del bloqueo

    @Test
    void theClockIsReadAfterTheLoanLockSoAWaitPastThePickupDeadlineRejectsTheDelivery() {
        MutableClock clock = new MutableClock(TODAY.atTime(9, 59, 58).atZone(BOGOTA).toInstant(), BOGOTA);
        PrestaLabProperties properties = new PrestaLabProperties("America/Bogota",
                new PrestaLabProperties.ServiceHours(LocalTime.of(8, 0), LocalTime.of(17, 0)),
                new PrestaLabProperties.ClockSettings(null, LocalTime.of(9, 0)),
                new PrestaLabProperties.Cors(List.of()));
        LoanDeliveryService slow = new LoanDeliveryService(loans, loanItems, transitions, catalog, loanService,
                properties, clock);
        Loan loan = approved(TODAY, TODAY.plusDays(2), TODAY.minusDays(3).atTime(9, 0), TODAY.atTime(10, 0));
        when(loans.findActiveByIdForUpdate(LOAN_ID)).thenAnswer(call -> {
            clock.advance(java.time.Duration.ofSeconds(5)); // la espera del bloqueo supera el plazo de las 10:00
            return Optional.of(loan);
        });

        assertThatThrownBy(() -> slow.deliver(LOAN_ID, STAFF)).isInstanceOfSatisfying(
                InvalidLoanTransitionException.class, ex -> assertThat(ex.getCode()).isEqualTo(ErrorCode.LOAN_NOT_APPROVED));

        verify(transitions, never()).commitTransition(any(), any(), any(), any());
    }
}
