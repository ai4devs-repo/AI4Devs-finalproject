package co.prestalab.auth.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Credenciales de inicio de sesion. Solo valida presencia y longitud maxima: no el formato ni el dominio del correo
 * (eso es del registro), para que un 400 no revele que dato esta mal (RN-01b.2). {@code toString} no imprime la
 * contrasena.
 */
@Schema(description = "Credenciales de inicio de sesión")
public record LoginRequest(
        @Schema(example = "ana@institucion.edu", maxLength = 150,
                description = "Sin validación de formato ni dominio en el inicio de sesión.")
        @NotBlank(message = "{co.prestalab.validation.Required.message}")
        @Size(max = 150, message = "{co.prestalab.validation.MaxLength.message}") String email,
        @Schema(example = "Clave2024", maxLength = 72, format = "password")
        @NotBlank(message = "{co.prestalab.validation.Required.message}")
        @Size(max = 72, message = "{co.prestalab.validation.MaxLength.message}") String password,
        @Schema(defaultValue = "false",
                description = "Reservado para SH-10 (cerrar la otra sesión tras ACTIVE_SESSION_EXISTS). Hasta entonces "
                        + "el servidor siempre desplaza la sesión anterior y este valor se ignora.")
        Boolean replaceExistingSession) {

    @Override
    public String toString() {
        return "LoginRequest[email=<oculto>, password=<oculta>]";
    }
}
