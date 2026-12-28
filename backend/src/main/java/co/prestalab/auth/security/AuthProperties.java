package co.prestalab.auth.security;

import co.prestalab.shared.security.Role;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/** Propiedades {@code prestalab.auth.*} del modulo (ADR 0001, 2.6.2). Los secretos viven en {@link AuthSecrets}. */
@Validated
@ConfigurationProperties(prefix = "prestalab.auth")
public record AuthProperties(
        @Valid @NotNull @DefaultValue RegisterRateLimit registerRateLimit,
        /** true solo detras de Vercel: toma la IP del primer valor de X-Forwarded-For (ADR 2.6.5). */
        @DefaultValue("false") boolean trustForwardedFor,
        /** Vida del access token; se recorta a la vida maxima de la sesion. */
        @NotNull @DefaultValue("PT15M") Duration accessTokenTtl,
        /** Inactividad del refresh token: se desliza con cada rotacion. */
        @NotNull @DefaultValue("PT30M") Duration refreshTokenTtl,
        /** Tolerancia de reloj al validar el JWT. */
        @NotNull @DefaultValue("PT30S") Duration clockSkew,
        @Valid @NotNull @DefaultValue SessionMaxLifetime sessionMaxLifetime,
        /** Atributo Secure de la cookie del refresh token; solo el perfil dev lo desactiva. */
        @DefaultValue("true") boolean refreshCookieSecure) {

    public AuthProperties {
        requirePositive(accessTokenTtl, "access-token-ttl");
        requirePositive(refreshTokenTtl, "refresh-token-ttl");
        if (clockSkew != null && clockSkew.isNegative()) {
            throw new IllegalArgumentException("prestalab.auth.clock-skew no puede ser negativo");
        }
    }

    /** Valores del ADR para pruebas y usos que solo necesitan el limitador y la IP. */
    public static AuthProperties of(RegisterRateLimit registerRateLimit, boolean trustForwardedFor) {
        return new AuthProperties(registerRateLimit, trustForwardedFor, Duration.ofMinutes(15),
                Duration.ofMinutes(30), Duration.ofSeconds(30),
                new SessionMaxLifetime(Duration.ofHours(1), Duration.ofHours(8), Duration.ofHours(8)), true);
    }

    private static void requirePositive(Duration value, String name) {
        if (value != null && (value.isZero() || value.isNegative())) {
            throw new IllegalArgumentException("prestalab.auth." + name + " debe ser positiva");
        }
    }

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

    /** Vida maxima absoluta de una sesion segun el rol de la cuenta al iniciar sesion (RN-SH09.1). */
    public record SessionMaxLifetime(
            @NotNull @DefaultValue("PT1H") Duration estudiante,
            @NotNull @DefaultValue("PT8H") Duration encargado,
            @NotNull @DefaultValue("PT8H") Duration admin) {

        public SessionMaxLifetime {
            requirePositive(estudiante, "session-max-lifetime.estudiante");
            requirePositive(encargado, "session-max-lifetime.encargado");
            requirePositive(admin, "session-max-lifetime.admin");
        }

        public Duration forRole(Role role) {
            return switch (role) {
                case ESTUDIANTE -> estudiante;
                case ENCARGADO -> encargado;
                case ADMIN -> admin;
            };
        }
    }
}
