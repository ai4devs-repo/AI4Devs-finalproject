package co.prestalab.auth.api;

/**
 * Datos de presentacion de una cuenta (nombre y correo) para otros modulos (ADR 0001, 1.4). Incluye tambien cuentas
 * dadas de baja, porque los prestamos y su historial las siguen referenciando por id (D-3). Nunca la entidad.
 */
public record UserSummaryView(Long id, String fullName, String email) {}
