package co.prestalab.auth.dto;

import co.prestalab.auth.domain.InstitutionalEmail;
import co.prestalab.auth.domain.StrongPassword;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Registro de una cuenta de estudiante (HU-01a). No existe campo de rol: toda cuenta registrada es ESTUDIANTE
 * (RN-01a.4); cualquier propiedad adicional del cuerpo se ignora.
 */
@Schema(description = "Datos de registro de un estudiante. El rol no se elige: siempre es ESTUDIANTE.")
public record RegisterRequest(
        @Schema(description = "Nombre completo", example = "Ana Pérez", minLength = 1, maxLength = 120)
        @NotBlank(message = "{co.prestalab.validation.Required.message}")
        @Size(max = 120, message = "{co.prestalab.validation.MaxLength.message}")
        String fullName,

        @Schema(description = "Correo institucional; debe terminar en @institucion.edu (sin distinguir mayúsculas).",
                example = "ana@institucion.edu", maxLength = 150)
        @NotBlank(message = "{co.prestalab.validation.Required.message}")
        @Size(max = 150, message = "{co.prestalab.validation.MaxLength.message}")
        @InstitutionalEmail
        String email,

        @Schema(description = "Al menos 8 caracteres (máximo 72 bytes), con al menos una letra y un número.",
                example = "Clave2024", minLength = 8, maxLength = 72, format = "password")
        @NotBlank(message = "{co.prestalab.validation.Required.message}")
        @StrongPassword
        String password) {

    /** Nunca incluye la contrasena: el record puede terminar en un log o en un mensaje de error. */
    @Override
    public String toString() {
        return "RegisterRequest[fullName=" + fullName + ", email=***, password=***]";
    }
}
