package co.prestalab.auth.dto;

import co.prestalab.shared.security.Role;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.OffsetDateTime;

/**
 * Respuesta de inicio de sesion y renovacion. El refresh token no va aqui: viaja solo en la cookie HttpOnly
 * {@code prestalab_rt}. {@code toString} no imprime el access token.
 */
@Schema(description = "Sesión iniciada o renovada")
public record AuthResponse(
        @Schema(description = "JWT HS256 de 15 min (claims sub, role, sid, iss, iat, exp). Solo en memoria del cliente.")
        String accessToken,
        @Schema(allowableValues = "Bearer", example = "Bearer") String tokenType,
        @Schema(example = "2026-11-03T14:37:05-05:00",
                description = "Vencimiento del access token (15 min, recortado a sessionExpiresAt).")
        OffsetDateTime expiresAt,
        @Schema(example = "2026-11-03T15:22:05-05:00",
                description = "Fin de la vida máxima de la sesión: 1 h ESTUDIANTE, 8 h ENCARGADO y ADMIN.")
        OffsetDateTime sessionExpiresAt,
        UserSummary user) {

    /** Datos mínimos de la cuenta para construir la interfaz según el rol. */
    @Schema(name = "AuthUser", description = "Cuenta autenticada")
    public record UserSummary(
            @Schema(example = "15") Long id,
            @Schema(example = "Ana Pérez") String fullName,
            Role role) {}

    @Override
    public String toString() {
        return "AuthResponse[accessToken=<oculto>, user=" + user + "]";
    }
}
