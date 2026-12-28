package co.prestalab.auth.security;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/** Propiedades {@code prestalab.auth.*} del modulo. */
@Validated
@ConfigurationProperties(prefix = "prestalab.auth")
public record AuthProperties(
        @Valid @NotNull @DefaultValue RegisterRateLimit registerRateLimit,
        /** true solo detras de Vercel: toma la IP del primer valor de X-Forwarded-For (ADR 2.6.5). */
        @DefaultValue("false") boolean trustForwardedFor) {

    /** Limite de intentos de registro por origen: ventana fija desde el primer intento (R-21). */
    public record RegisterRateLimit(
            @Min(1) @DefaultValue("10") int maxAttempts,
            @NotNull @DefaultValue("PT15M") Duration window) {

        public RegisterRateLimit {
            if (window != null && (window.isZero() || window.isNegative())) {
                throw new IllegalArgumentException("prestalab.auth.register-rate-limit.window debe ser positiva");
            }
        }
    }
}
