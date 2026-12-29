package co.prestalab.loans.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import co.prestalab.loans.domain.ClosureReason;
import co.prestalab.loans.domain.LoanStatus;
import co.prestalab.loans.entity.Loan;
import co.prestalab.loans.repository.LoanRepository;
import co.prestalab.shared.exception.ConcurrentModificationException;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class LoanSystemClosureServiceTest {

    private static final ZoneId BOGOTA = ZoneId.of("America/Bogota");
    private static final LocalDate TODAY = LocalDate.of(2031, 6, 10);

    @Mock
    private LoanRepository loans;
    @Mock
    private LoanTransitionService transitions;

    private LoanSystemClosureService serviceAt(LocalDateTime now) {
        return new LoanSystemClosureService(loans, transitions, Clock.fixed(now.atZone(BOGOTA).toInstant(), BOGOTA));
    }

    private Loan requested(LocalDate start) {
        return Loan.request(7L, start, start);
    }

    private Loan approvedWithDeadline(LocalDateTime deadline) {
        Loan loan = requested(TODAY);
        loan.approve(3L, TODAY.atTime(8, 0), deadline);
        return loan;
    }

    // ---- closeUnresolved ----

    @Test
    void closeUnresolvedRejectsARequestWhoseStartDayPassedAsTheSystem() {
        Loan loan = requested(TODAY.minusDays(1));
        LocalDateTime now = TODAY.atTime(0, 5, 3);
        when(loans.findActiveByIdForUpdate(5L)).thenReturn(Optional.of(loan));

        assertThat(serviceAt(now).closeUnresolved(5L)).isTrue();

        assertThat(loan.getStatus()).isEqualTo(LoanStatus.RECHAZADO);
        assertThat(loan.getClosureReason()).isEqualTo(ClosureReason.SIN_RESOLVER_A_TIEMPO);
        assertThat(loan.getClosedBy()).isNull();
        verify(transitions).commitTransition(loan, LoanStatus.SOLICITADO, null, now);
    }

    @Test
    void closeUnresolvedSkipsARequestStartingToday() {
        Loan loan = requested(TODAY);
        when(loans.findActiveByIdForUpdate(5L)).thenReturn(Optional.of(loan));

        assertThat(serviceAt(TODAY.atTime(23, 59)).closeUnresolved(5L)).isFalse();

        assertThat(loan.getStatus()).isEqualTo(LoanStatus.SOLICITADO);
        verifyNoInteractions(transitions);
    }

    @Test
    void closeUnresolvedSkipsALoanThatAlreadyChangedOrDoesNotExist() {
        Loan approved = approvedWithDeadline(TODAY.atTime(10, 0));
        when(loans.findActiveByIdForUpdate(5L)).thenReturn(Optional.of(approved));
        when(loans.findActiveByIdForUpdate(6L)).thenReturn(Optional.empty());
        LoanSystemClosureService service = serviceAt(TODAY.plusDays(2).atTime(0, 5));

        assertThat(service.closeUnresolved(5L)).isFalse();
        assertThat(service.closeUnresolved(6L)).isFalse();

        verifyNoInteractions(transitions);
    }

    @Test
    void closeUnresolvedPropagatesAConcurrentModification() {
        Loan loan = requested(TODAY.minusDays(1));
        when(loans.findActiveByIdForUpdate(5L)).thenReturn(Optional.of(loan));
        when(transitions.commitTransition(any(), any(), isNull(), any()))
                .thenThrow(new ConcurrentModificationException());

        assertThatThrownBy(() -> serviceAt(TODAY.atTime(0, 5)).closeUnresolved(5L))
                .isInstanceOf(ConcurrentModificationException.class);
    }

    // ---- closeNotPickedUp ----

    @Test
    void closeNotPickedUpClosesExactlyAtTheDeadline() {
        LocalDateTime deadline = TODAY.atTime(10, 0);
        Loan loan = approvedWithDeadline(deadline);
        when(loans.findActiveByIdForUpdate(5L)).thenReturn(Optional.of(loan));

        assertThat(serviceAt(deadline).closeNotPickedUp(5L)).isTrue();

        assertThat(loan.getStatus()).isEqualTo(LoanStatus.RECHAZADO);
        assertThat(loan.getClosureReason()).isEqualTo(ClosureReason.NO_RECOGIDO);
        ArgumentCaptor<LocalDateTime> at = ArgumentCaptor.forClass(LocalDateTime.class);
        verify(transitions).commitTransition(eq(loan), eq(LoanStatus.APROBADO), isNull(), at.capture());
        assertThat(at.getValue()).isEqualTo(deadline);
    }

    @Test
    void closeNotPickedUpSkipsOneSecondBeforeTheDeadline() {
        Loan loan = approvedWithDeadline(TODAY.atTime(10, 0));
        when(loans.findActiveByIdForUpdate(5L)).thenReturn(Optional.of(loan));

        assertThat(serviceAt(TODAY.atTime(9, 59, 59)).closeNotPickedUp(5L)).isFalse();

        assertThat(loan.getStatus()).isEqualTo(LoanStatus.APROBADO);
        verify(transitions, never()).commitTransition(any(), any(), any(), any());
    }

    @Test
    void closeNotPickedUpSkipsADeliveredOrMissingLoan() {
        Loan delivered = approvedWithDeadline(TODAY.atTime(10, 0));
        delivered.deliver(3L, TODAY.atTime(9, 0));
        when(loans.findActiveByIdForUpdate(5L)).thenReturn(Optional.of(delivered));
        when(loans.findActiveByIdForUpdate(6L)).thenReturn(Optional.empty());
        LoanSystemClosureService service = serviceAt(TODAY.atTime(12, 0));

        assertThat(service.closeNotPickedUp(5L)).isFalse();
        assertThat(service.closeNotPickedUp(6L)).isFalse();

        verifyNoInteractions(transitions);
    }
}
