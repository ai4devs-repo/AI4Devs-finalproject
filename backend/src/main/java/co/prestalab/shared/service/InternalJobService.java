package co.prestalab.shared.service;

import co.prestalab.shared.exception.ErrorCode;
import co.prestalab.shared.exception.InternalJobFailedException;
import co.prestalab.shared.exception.ResourceNotFoundException;
import co.prestalab.shared.job.InternalJob;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.stereotype.Service;

/**
 * Ejecuta tareas internas por nombre o por grupo (ADR 0001, D-27). Dentro de un grupo se respeta el orden de los
 * beans ({@code @Order}). Una tarea que falla no impide las demas: al final se lanza
 * {@link InternalJobFailedException} con los nombres que fallaron.
 */
@Service
@RequiredArgsConstructor
public class InternalJobService {

    private static final Logger log = LoggerFactory.getLogger(InternalJobService.class);
    private static final String MDC_JOB = "job";

    private final List<InternalJob> jobs;
    private final Clock clock;

    /**
     * Ejecuta todas las tareas del grupo.
     *
     * @throws InternalJobFailedException alguna tarea fallo (las demas se ejecutaron igual)
     */
    public void runGroup(String group) {
        List<InternalJob> selected = jobs.stream().filter(job -> job.group().filter(group::equals).isPresent())
                .toList();
        runAll(selected);
    }

    /**
     * Ejecuta una tarea por su nombre.
     *
     * @throws ResourceNotFoundException {@code NOT_FOUND}: no existe una tarea con ese nombre
     * @throws InternalJobFailedException la tarea fallo
     */
    public void runByName(String name) {
        InternalJob job = jobs.stream().filter(candidate -> candidate.name().equals(name)).findFirst()
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.NOT_FOUND));
        runAll(List.of(job));
    }

    private void runAll(List<InternalJob> selected) {
        Instant now = clock.instant();
        List<String> failed = new ArrayList<>();
        for (InternalJob job : selected) {
            if (!runOne(job, now)) {
                failed.add(job.name());
            }
        }
        if (!failed.isEmpty()) {
            throw new InternalJobFailedException(failed);
        }
    }

    private boolean runOne(InternalJob job, Instant now) {
        long start = System.nanoTime();
        MDC.put(MDC_JOB, job.name());
        try {
            log.info("job_started job={}", job.name());
            job.run(now);
            log.info("job_finished job={} durationMs={}", job.name(), (System.nanoTime() - start) / 1_000_000);
            return true;
        } catch (RuntimeException ex) {
            log.error("job_failed job={} durationMs={}", job.name(), (System.nanoTime() - start) / 1_000_000, ex);
            return false;
        } finally {
            MDC.remove(MDC_JOB);
        }
    }
}
