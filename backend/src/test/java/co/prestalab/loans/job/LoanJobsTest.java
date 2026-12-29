package co.prestalab.loans.job;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;

import co.prestalab.loans.service.LoanClosureSweepService;
import co.prestalab.shared.exception.InternalJobFailedException;
import co.prestalab.shared.job.JobExecutor;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class LoanJobsTest {

    private static final ZoneId BOGOTA = ZoneId.of("America/Bogota");
    private static final Instant NOW = LocalDateTime.of(2031, 6, 10, 10, 0).atZone(BOGOTA).toInstant();
    private final Clock clock = Clock.fixed(NOW, BOGOTA);

    @Mock
    private LoanClosureSweepService sweep;

    private final JobExecutor executor = new JobExecutor(clock);

    @Test
    void dailyReviewIsInTheDailyGroupAndClosesUnresolvedWithTheLocalInstant() {
        DailyLoanReviewJob job = new DailyLoanReviewJob(sweep, executor, clock);

        job.run(NOW);

        assertThat(job.name()).isEqualTo("daily-review");
        assertThat(job.group()).contains("daily");
        verify(sweep).closeUnresolved(LocalDateTime.of(2031, 6, 10, 10, 0));
    }

    @Test
    void pickupExpirationHasNoGroupAndClosesNotPickedUp() {
        PickupExpirationJob job = new PickupExpirationJob(sweep, executor, clock);

        job.run(NOW);

        assertThat(job.name()).isEqualTo("pickup-expiration");
        assertThat(job.group()).isEmpty();
        verify(sweep).closeNotPickedUp(LocalDateTime.of(2031, 6, 10, 10, 0));
    }

    @Test
    void runPropagatesFailuresButScheduledTriggersSwallowThem() {
        DailyLoanReviewJob daily = new DailyLoanReviewJob(sweep, executor, clock);
        PickupExpirationJob pickup = new PickupExpirationJob(sweep, executor, clock);
        doThrow(new InternalJobFailedException(List.of("loan:1"))).when(sweep).closeUnresolved(
                LocalDateTime.of(2031, 6, 10, 10, 0));
        doThrow(new InternalJobFailedException(List.of("loan:2"))).when(sweep).closeNotPickedUp(
                LocalDateTime.of(2031, 6, 10, 10, 0));

        assertThatThrownBy(() -> daily.run(NOW)).isInstanceOf(InternalJobFailedException.class);
        assertThatCode(daily::scheduled).doesNotThrowAnyException();
        assertThatCode(pickup::scheduled).doesNotThrowAnyException();
    }

    @Test
    void scheduledTriggersRunTheJobThroughTheExecutor() {
        new DailyLoanReviewJob(sweep, executor, clock).scheduled();
        new PickupExpirationJob(sweep, executor, clock).scheduled();

        verify(sweep).closeUnresolved(LocalDateTime.of(2031, 6, 10, 10, 0));
        verify(sweep).closeNotPickedUp(LocalDateTime.of(2031, 6, 10, 10, 0));
    }
}
