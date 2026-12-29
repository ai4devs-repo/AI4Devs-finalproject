package co.prestalab.shared.job;

import co.prestalab.shared.web.RequestTraceFilter;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.stereotype.Component;

/**
 * Ejecuta una tarea interna con su traza (ADR 0001, secciones 2.7 y 2.9): abre un MDC propio con
 * {@code requestId=job-<nombre>-<uuid>}, {@code userId=SYSTEM} y {@code job}, y registra inicio, fin y duracion. Lo usan
 * tanto el planificador ({@code @Scheduled}) como el endpoint {@code /api/internal/jobs/*}. Un fallo se registra y se
 * informa al llamador con {@code false}; nunca se propaga. No registra datos de personas.
 */
@Component
@RequiredArgsConstructor
public class JobExecutor {

    public static final String MDC_JOB = "job";
    public static final String SYSTEM_USER = "SYSTEM";

    private static final Logger log = LoggerFactory.getLogger(JobExecutor.class);

    private final Clock clock;

    /** Ejecuta la tarea con el instante del reloj inyectado. */
    public boolean execute(InternalJob job) {
        return execute(job, clock.instant());
    }

    /**
     * Ejecuta la tarea con el instante dado.
     *
     * @return {@code true} si termino bien; {@code false} si lanzo una excepcion (ya registrada)
     */
    public boolean execute(InternalJob job, Instant now) {
        long start = System.nanoTime();
        MDC.put(RequestTraceFilter.MDC_REQUEST_ID, "job-" + job.name() + "-" + UUID.randomUUID());
        MDC.put(RequestTraceFilter.MDC_USER_ID, SYSTEM_USER);
        MDC.put(MDC_JOB, job.name());
        try {
            log.info("job_started job={}", job.name());
            job.run(now);
            log.info("job_finished job={} durationMs={}", job.name(), elapsedMs(start));
            return true;
        } catch (RuntimeException ex) {
            log.error("job_failed job={} durationMs={}", job.name(), elapsedMs(start), ex);
            return false;
        } finally {
            MDC.remove(MDC_JOB);
            MDC.remove(RequestTraceFilter.MDC_USER_ID);
            MDC.remove(RequestTraceFilter.MDC_REQUEST_ID);
        }
    }

    private static long elapsedMs(long startNanos) {
        return (System.nanoTime() - startNanos) / 1_000_000;
    }
}
