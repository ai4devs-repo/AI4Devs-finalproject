package co.prestalab.shared.service;

import co.prestalab.shared.exception.ErrorCode;
import co.prestalab.shared.exception.InternalJobFailedException;
import co.prestalab.shared.exception.ResourceNotFoundException;
import co.prestalab.shared.job.InternalJob;
import co.prestalab.shared.job.JobExecutor;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * Ejecuta tareas internas por nombre o por grupo (ADR 0001, D-27). Dentro de un grupo se respeta el orden de los
 * beans ({@code @Order}). Una tarea que falla no impide las demas: al final se lanza
 * {@link InternalJobFailedException} con los nombres que fallaron.
 */
@Service
@RequiredArgsConstructor
public class InternalJobService {

    private final List<InternalJob> jobs;
    private final JobExecutor executor;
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
            if (!executor.execute(job, now)) {
                failed.add(job.name());
            }
        }
        if (!failed.isEmpty()) {
            throw new InternalJobFailedException(failed);
        }
    }
}
