package co.prestalab.auth.security;

import co.prestalab.shared.exception.TooManyRequestsException;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Limitador de intentos de registro por origen (ADR 2.6.5 y R-21): en memoria por instancia, con una ventana fija que
 * empieza en el primer intento de la serie. Cuenta todos los intentos que llegan al servicio (el registro puede
 * revelar si un correo existe). Admite {@code maxAttempts} intentos por ventana; los siguientes reciben 429 con
 * {@code Retry-After} hasta que se cumpla la ventana, momento en que el contador del origen vuelve a 0. Usa el
 * {@link Clock} inyectado; la cache solo acota la memoria (tamano y expiracion), no decide el limite.
 */
@Component
public class RegistrationRateLimiter {

    private static final Logger log = LoggerFactory.getLogger(RegistrationRateLimiter.class);
    private static final long MAX_TRACKED_ORIGINS = 100_000;

    private final Clock clock;
    private final int maxAttempts;
    private final Duration window;
    private final Cache<String, Series> series;

    public RegistrationRateLimiter(Clock clock, AuthProperties properties) {
        this.clock = clock;
        this.maxAttempts = properties.registerRateLimit().maxAttempts();
        this.window = properties.registerRateLimit().window();
        this.series = Caffeine.newBuilder()
                .maximumSize(MAX_TRACKED_ORIGINS)
                .expireAfterWrite(window.plusMinutes(1))
                .build();
    }

    /**
     * Registra un intento del origen.
     *
     * @throws TooManyRequestsException si el origen ya agoto su cupo en la ventana vigente
     */
    public void checkAndRecord(String origin) {
        Instant now = clock.instant();
        Decision decision = new Decision();
        series.asMap().compute(origin, (key, current) -> {
            Series active = current == null || !now.isBefore(current.start().plus(window))
                    ? new Series(now, 0) : current;
            if (active.attempts() >= maxAttempts) {
                decision.retryAfterSeconds = Math.max(1, secondsUntil(now, active.start().plus(window)));
                return active;
            }
            return new Series(active.start(), active.attempts() + 1);
        });
        if (decision.retryAfterSeconds > 0) {
            log.warn("register_rate_limited origin={} retryAfterSeconds={}", origin, decision.retryAfterSeconds);
            throw new TooManyRequestsException(decision.retryAfterSeconds);
        }
    }

    private static long secondsUntil(Instant now, Instant end) {
        Duration remaining = Duration.between(now, end);
        long seconds = remaining.getSeconds();
        return remaining.getNano() > 0 ? seconds + 1 : seconds;
    }

    private record Series(Instant start, int attempts) {}

    private static final class Decision {
        private long retryAfterSeconds;
    }
}
