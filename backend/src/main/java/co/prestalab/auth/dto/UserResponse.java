package co.prestalab.auth.dto;

import co.prestalab.shared.security.Role;
import io.swagger.v3.oas.annotations.media.Schema;

/** Cuenta de usuario sin datos sensibles (nunca el hash de la contrasena). */
@Schema(description = "Cuenta de usuario")
public record UserResponse(
        @Schema(example = "15") Long id,
        @Schema(example = "Ana Pérez") String fullName,
        @Schema(example = "ana@institucion.edu") String email,
        Role role) {}
