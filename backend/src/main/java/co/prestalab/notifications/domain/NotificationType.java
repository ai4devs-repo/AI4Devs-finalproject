package co.prestalab.notifications.domain;

/**
 * Tipos de alerta (columna {@code notifications.notification_type}, migracion V6; mismos valores que el ENUM de MySQL).
 * En la entrega 3 solo se emiten {@link #NO_RECOGIDO} y {@link #SIN_RESOLVER_A_TIEMPO}; los otros dos llegan con SH-02
 * y SH-06.
 */
public enum NotificationType {
    PRESTAMO_VENCIDO,
    PROXIMO_A_VENCER,
    NO_RECOGIDO,
    SIN_RESOLVER_A_TIEMPO
}
