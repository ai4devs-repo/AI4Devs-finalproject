package co.prestalab.catalog.api;

/**
 * Estado de un equipo activo leido bajo bloqueo (ADR 0001, 1.4). {@code requestable} es {@code true} si esta
 * DISPONIBLE (no en MANTENIMIENTO, RN-04.6); los equipos dados de baja no se devuelven. Nunca la entidad.
 */
public record EquipmentSnapshot(Long id, String inventoryCode, String name, int totalUnits, boolean requestable) {}
