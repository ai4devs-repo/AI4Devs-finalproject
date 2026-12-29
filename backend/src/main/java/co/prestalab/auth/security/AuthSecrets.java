package co.prestalab.auth.security;

import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/**
 * Secretos del modulo, siempre desde variables de entorno ({@code JWT_SECRET}, {@code SEED_PASSWORD}). Separados de
 * {@link AuthProperties} y con {@code toString} cubierto para que ningun log o traza los imprima.
 */
@Validated
@ConfigurationProperties(prefix = "prestalab.auth")
public record AuthSecrets(
        /** Clave HS256 del access token: al menos 32 bytes (256 bits); si es mas corta el arranque falla. */
        @NotBlank String jwtSecret,
        /** Contrasena de las cuentas de demostracion (perfiles dev o demo). Vacia: no se siembra nada. */
        @DefaultValue("") String seedPassword) {

    public static final int MIN_JWT_SECRET_BYTES = 32;

    public AuthSecrets {
        if (jwtSecret != null && !jwtSecret.isBlank()
                && jwtSecret.getBytes(java.nio.charset.StandardCharsets.UTF_8).length < MIN_JWT_SECRET_BYTES) {
            throw new IllegalArgumentException("JWT_SECRET debe tener al menos " + MIN_JWT_SECRET_BYTES
                    + " bytes (256 bits)");
        }
    }

    @Override
    public String toString() {
        return "AuthSecrets[REDACTED]";
    }
}
