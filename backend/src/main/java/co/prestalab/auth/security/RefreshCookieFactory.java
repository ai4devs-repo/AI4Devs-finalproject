package co.prestalab.auth.security;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;

/**
 * Cookie del refresh token (ADR 2.6.2): {@code HttpOnly}, {@code Secure} (desactivable solo en dev),
 * {@code SameSite=Strict}, {@code Path=/api/auth}, {@code Max-Age} hasta su vencimiento.
 */
@Component
@RequiredArgsConstructor
public class RefreshCookieFactory {

    public static final String COOKIE_NAME = "prestalab_rt";
    public static final String COOKIE_PATH = "/api/auth";

    private final AuthProperties properties;
    private final Clock clock;

    public ResponseCookie issue(String rawToken, LocalDateTime expiresAt) {
        long seconds = Math.max(0, Duration.between(LocalDateTime.now(clock), expiresAt).getSeconds());
        return base(rawToken).maxAge(seconds).build();
    }

    public ResponseCookie clear() {
        return base("").maxAge(0).build();
    }

    private ResponseCookie.ResponseCookieBuilder base(String value) {
        return ResponseCookie.from(COOKIE_NAME, value)
                .httpOnly(true)
                .secure(properties.refreshCookieSecure())
                .sameSite("Strict")
                .path(COOKIE_PATH);
    }
}
