package co.prestalab.shared.job;

import java.time.Instant;
import java.util.Optional;

/**
 * Tarea interna que dispara el cron externo (Vercel) o el planificador local mediante
 * {@code /api/internal/jobs/*}. Debe ser idempotente: dos ejecuciones seguidas o simultaneas dejan el mismo resultado.
 * Si el orden dentro de un grupo importa, se declara con {@code @Order} en la implementacion.
 */
public interface InternalJob {

    /** Nombre unico, el que se usa en {@code /api/internal/jobs/{name}}. */
    String name();

    /** Grupo al que pertenece (por ejemplo {@code daily}); vacio si solo se dispara por su nombre. */
    default Optional<String> group() {
        return Optional.empty();
    }

    /**
     * Ejecuta la tarea. Lanza una excepcion si alguna parte del trabajo fallo (despues de intentar todo lo demas).
     *
     * @param now instante de la ejecucion (del {@code Clock} inyectado)
     */
    void run(Instant now);
}
