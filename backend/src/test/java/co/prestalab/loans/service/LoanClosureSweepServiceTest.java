package co.prestalab.loans.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import co.prestalab.loans.repository.LoanClosureRepository;
import co.prestalab.shared.exception.InternalJobFailedException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.stream.LongStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class LoanClosureSweepServiceTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2031, 6, 10, 0, 5);

    @Mock
    private LoanClosureRepository candidates;
    @Mock
    private LoanSystemClosureService closures;

    private LoanClosureSweepService service() {
        return new LoanClosureSweepService(candidates, closures);
    }

    @Test
    void closeUnresolvedClosesEachCandidateAndCountsOnlyTheClosedOnes() {
        when(candidates.findUnresolvedIds(eq(NOW.toLocalDate()), eq(0L), any())).thenReturn(List.of(1L, 2L, 3L));
        when(closures.closeUnresolved(1L)).thenReturn(true);
        when(closures.closeUnresolved(2L)).thenReturn(false);
        when(closures.closeUnresolved(3L)).thenReturn(true);

        assertThat(service().closeUnresolved(NOW)).isEqualTo(2);
    }

    @Test
    void closeUnresolvedWithNoCandidatesDoesNothing() {
        when(candidates.findUnresolvedIds(any(LocalDate.class), eq(0L), any())).thenReturn(List.of());

        assertThat(service().closeUnresolved(NOW)).isZero();
        Mockito.verifyNoInteractions(closures);
    }

    @Test
    void aFailingLoanDoesNotStopTheRestAndTheSweepReportsIt() {
        when(candidates.findUnresolvedIds(any(LocalDate.class), eq(0L), any())).thenReturn(List.of(1L, 2L, 3L));
        when(closures.closeUnresolved(1L)).thenReturn(true);
        when(closures.closeUnresolved(2L)).thenThrow(new IllegalStateException("boom"));
        when(closures.closeUnresolved(3L)).thenReturn(true);

        assertThatThrownBy(() -> service().closeUnresolved(NOW)).isInstanceOfSatisfying(
                InternalJobFailedException.class, ex -> assertThat(ex.getFailedJobs()).containsExactly("loan:2"));

        verify(closures).closeUnresolved(3L);
    }

    @Test
    void batchesAdvanceByKeySoAFailingLoanIsNeverRetried() {
        List<Long> first = LongStream.rangeClosed(1, LoanClosureSweepService.BATCH_SIZE).boxed().toList();
        when(candidates.findUnresolvedIds(any(LocalDate.class), eq(0L), any())).thenReturn(first);
        when(candidates.findUnresolvedIds(any(LocalDate.class), eq((long) LoanClosureSweepService.BATCH_SIZE), any()))
                .thenReturn(List.of(201L));
        when(closures.closeUnresolved(anyLong())).thenReturn(true);
        when(closures.closeUnresolved(1L)).thenThrow(new IllegalStateException("boom"));

        assertThatThrownBy(() -> service().closeUnresolved(NOW)).isInstanceOf(InternalJobFailedException.class);

        InOrder order = Mockito.inOrder(candidates, closures);
        order.verify(candidates).findUnresolvedIds(any(LocalDate.class), eq(0L), any());
        order.verify(closures).closeUnresolved(200L);
        order.verify(candidates).findUnresolvedIds(any(LocalDate.class), eq(200L), any());
        order.verify(closures).closeUnresolved(201L);
    }

    @Test
    void closeNotPickedUpClosesTheCandidatesWithTheGivenInstant() {
        LocalDateTime now = LocalDateTime.of(2031, 6, 10, 10, 0);
        when(candidates.findNotPickedUpIds(eq(now), eq(0L), any())).thenReturn(List.of(9L));
        when(closures.closeNotPickedUp(9L)).thenReturn(true);

        assertThat(service().closeNotPickedUp(now)).isEqualTo(1);
    }

    @Test
    void closeNotPickedUpReportsFailuresAfterTryingEverything() {
        LocalDateTime now = LocalDateTime.of(2031, 6, 10, 10, 0);
        when(candidates.findNotPickedUpIds(eq(now), eq(0L), any())).thenReturn(List.of(9L, 10L));
        when(closures.closeNotPickedUp(9L)).thenThrow(new IllegalStateException("boom"));
        when(closures.closeNotPickedUp(10L)).thenReturn(true);

        assertThatThrownBy(() -> service().closeNotPickedUp(now)).isInstanceOf(InternalJobFailedException.class);
        verify(closures).closeNotPickedUp(10L);
    }
}
