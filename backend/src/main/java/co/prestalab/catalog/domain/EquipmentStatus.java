package co.prestalab.catalog.domain;

/**
 * Estado operativo de un equipo (RN-02a.4), columna {@code equipment.status}. MANTENIMIENTO se muestra como
 * "No disponible" y no admite nuevas solicitudes, pero no afecta los prestamos ya APROBADO, ENTREGADO o VENCIDO.
 * La baja no es un estado: es {@code deleted_at} (RN-02b.1).
 */
public enum EquipmentStatus {
    DISPONIBLE,
    MANTENIMIENTO
}
