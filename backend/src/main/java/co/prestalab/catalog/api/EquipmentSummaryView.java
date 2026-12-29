package co.prestalab.catalog.api;

/**
 * Codigo y nombre de un equipo para mostrar (ADR 0001, 1.4). Incluye equipos dados de baja: los prestamos los siguen
 * referenciando por id para el historial. Dato de presentacion, nunca de decision.
 */
public record EquipmentSummaryView(Long id, String inventoryCode, String name) {}
