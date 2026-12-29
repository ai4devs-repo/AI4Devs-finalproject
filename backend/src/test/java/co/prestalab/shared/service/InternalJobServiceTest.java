package co.prestalab.shared.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import co.prestalab.shared.exception.ErrorCode;
import co.prestalab.shared.exception.InternalJobFailedException;
import co.prestalab.shared.exception.ResourceNotFoundException;
import co.prestalab.shared.job.InternalJob;
import co.prestalab.shared.job.JobExecutor;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class InternalJobServiceTest {

    private static final Instant NOW = Instant.parse("2031-06-10T14:00:00Z");
    private final Clock clock = Clock.fixed(NOW, ZoneId.of("America/Bogota"));
    private final List<String> calls = new ArrayList<>();
    private final List<Instant> instants = new ArrayList<>();

    private InternalJob job(String name, String group, boolean fails) {
        return new InternalJob() {
            @Override
            public String name() {
                return name;
            }

            @Override
            public Optional<String> group() {
                return Optional.ofNullable(group);
            }

            @Override
            public void run(Instant now) {
                calls.add(name);
                instants.add(now);
                if (fails) {
                    throw new IllegalStateException("fallo " + name);
                }
            }
        };
    }

    @Test
    void runGroupExecutesOnlyThatGroupInOrderWithTheClockInstant() {
        InternalJobService service = new InternalJobService(
                List.of(job("a", "daily", false), job("solo", null, false), job("b", "daily", false)), new JobExecutor(clock), clock);

        service.runGroup("daily");

        assertThat(calls).containsExactly("a", "b");
        assertThat(instants).containsOnly(NOW);
    }

    @Test
    void runGroupKeepsGoingAfterAFailureAndThenReportsIt() {
        InternalJobService service = new InternalJobService(
                List.of(job("a", "daily", true), job("b", "daily", false)), new JobExecutor(clock), clock);

        assertThatThrownBy(() -> service.runGroup("daily")).isInstanceOfSatisfying(InternalJobFailedException.class,
                ex -> assertThat(ex.getFailedJobs()).containsExactly("a"));
        assertThat(calls).containsExactly("a", "b");
    }

    @Test
    void runGroupWithNoJobsDoesNothing() {
        new InternalJobService(List.of(job("a", "daily", false)), new JobExecutor(clock), clock).runGroup("otro");

        assertThat(calls).isEmpty();
    }

    @Test
    void runByNameExecutesThatJob() {
        InternalJobService service = new InternalJobService(List.of(job("a", "daily", false), job("b", null, false)), new JobExecutor(clock), clock);

        service.runByName("b");

        assertThat(calls).containsExactly("b");
    }

    @Test
    void runByNameWithUnknownNameIsNotFound() {
        InternalJobService service = new InternalJobService(List.of(job("a", null, false)), new JobExecutor(clock), clock);

        assertThatThrownBy(() -> service.runByName("zzz")).isInstanceOfSatisfying(ResourceNotFoundException.class,
                ex -> assertThat(ex.getCode()).isEqualTo(ErrorCode.NOT_FOUND));
        assertThat(calls).isEmpty();
    }

    @Test
    void runByNameReportsAFailingJob() {
        InternalJobService service = new InternalJobService(List.of(job("a", null, true)), new JobExecutor(clock), clock);

        assertThatThrownBy(() -> service.runByName("a")).isInstanceOf(InternalJobFailedException.class);
    }
}
