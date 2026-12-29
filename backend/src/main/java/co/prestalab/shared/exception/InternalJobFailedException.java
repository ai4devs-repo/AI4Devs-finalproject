package co.prestalab.shared.exception;

import java.util.List;

/**
 * Una o mas tareas internas fallaron. Se responde 500 {@code INTERNAL_ERROR} (manejador generico): el detalle queda
 * solo en el log, nunca en la respuesta.
 */
public class InternalJobFailedException extends RuntimeException {

    private final transient List<String> failedJobs;

    public InternalJobFailedException(List<String> failedJobs) {
        super("Tareas con fallos: " + String.join(", ", failedJobs));
        this.failedJobs = List.copyOf(failedJobs);
    }

    public List<String> getFailedJobs() {
        return failedJobs;
    }
}
