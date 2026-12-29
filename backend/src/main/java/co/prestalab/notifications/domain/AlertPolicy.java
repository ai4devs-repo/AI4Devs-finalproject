package co.prestalab.notifications.domain;

import java.util.Optional;

/**
 * Que alerta genera el cierre de un prestamo y a quien (RN-05e.3, RN-05a.11). El motivo llega como texto (nombre del
 * enum de {@code loans}) porque un modulo no depende del dominio de otro.
 */
public final class AlertPolicy {

    /** Quienes reciben la alerta. */
    public enum Audience {
        /** El titular del prestamo. */
        HOLDER,
        /** El titular y todos los ENCARGADO activos (no ADMIN). */
        HOLDER_AND_STAFF
    }

    /** Tipo de alerta y su audiencia. */
    public record Alert(NotificationType type, Audience audience) {}

    private AlertPolicy() {}

    /** Alerta que corresponde al motivo de cierre; vacio para cualquier otro motivo o {@code null}. */
    public static Optional<Alert> forClosureReason(String closureReason) {
        if (closureReason == null) {
            return Optional.empty();
        }
        return switch (closureReason) {
            case "NO_RECOGIDO" -> Optional.of(new Alert(NotificationType.NO_RECOGIDO, Audience.HOLDER_AND_STAFF));
            case "SIN_RESOLVER_A_TIEMPO" ->
                Optional.of(new Alert(NotificationType.SIN_RESOLVER_A_TIEMPO, Audience.HOLDER));
            default -> Optional.empty();
        };
    }
}
