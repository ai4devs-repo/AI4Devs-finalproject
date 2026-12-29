package co.prestalab.shared.job;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;

/** H-02: cada ejecucion lleva su traza (requestId job-nombre-uuid, userId SYSTEM) y registra inicio, fin y duracion. */
class JobExecutorTest {

    private static final Instant NOW = Instant.parse("2031-06-10T14:00:00Z");
    private final JobExecutor executor = new JobExecutor(Clock.fixed(NOW, ZoneId.of("America/Bogota")));
    private final ListAppender<ILoggingEvent> appender = new ListAppender<>();
    private final Logger logger = (Logger) LoggerFactory.getLogger(JobExecutor.class);

    @BeforeEach
    void attach() {
        appender.start();
        logger.addAppender(appender);
    }

    @AfterEach
    void detach() {
        logger.detachAppender(appender);
        MDC.clear();
    }

    private static InternalJob job(String name, List<Map<String, String>> seenMdc, List<Instant> seenNow,
            boolean fails) {
        return new InternalJob() {
            @Override
            public String name() {
                return name;
            }

            @Override
            public void run(Instant now) {
                seenMdc.add(MDC.getCopyOfContextMap());
                seenNow.add(now);
                if (fails) {
                    throw new IllegalStateException("fallo interno");
                }
            }
        };
    }

    @Test
    void runsWithATraceInTheMdcAndLogsStartFinishAndDuration() {
        List<Map<String, String>> mdc = new ArrayList<>();
        List<Instant> nows = new ArrayList<>();

        boolean ok = executor.execute(job("daily-review", mdc, nows, false));

        assertThat(ok).isTrue();
        assertThat(nows).containsExactly(NOW);
        assertThat(mdc.get(0)).containsEntry("userId", "SYSTEM").containsEntry("job", "daily-review");
        assertThat(mdc.get(0).get("requestId")).matches("job-daily-review-[0-9a-f-]{36}");
        assertThat(appender.list).extracting(ILoggingEvent::getFormattedMessage).anyMatch(m -> m.equals(
                "job_started job=daily-review")).anyMatch(m -> m.matches("job_finished job=daily-review durationMs=\\d+"));
        assertThat(MDC.getCopyOfContextMap()).isNullOrEmpty();
    }

    @Test
    void eachExecutionGetsItsOwnIdentifier() {
        List<Map<String, String>> mdc = new ArrayList<>();
        List<Instant> nows = new ArrayList<>();

        executor.execute(job("a", mdc, nows, false));
        executor.execute(job("a", mdc, nows, false));

        assertThat(mdc.get(0).get("requestId")).isNotEqualTo(mdc.get(1).get("requestId"));
    }

    @Test
    void aFailureIsLoggedWithDurationReturnedAsFalseAndTheMdcIsCleaned() {
        boolean ok = executor.execute(job("pickup-expiration", new ArrayList<>(), new ArrayList<>(), true), NOW);

        assertThat(ok).isFalse();
        assertThat(appender.list).extracting(ILoggingEvent::getFormattedMessage)
                .anyMatch(m -> m.matches("job_failed job=pickup-expiration durationMs=\\d+"));
        assertThat(MDC.getCopyOfContextMap()).isNullOrEmpty();
    }
}
