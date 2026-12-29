package co.prestalab.auth.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import co.prestalab.shared.config.PrestaLabProperties;
import co.prestalab.shared.exception.ErrorCode;
import co.prestalab.shared.exception.ForbiddenOperationException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseCookie;
import org.springframework.mock.web.MockHttpServletRequest;

class SameOriginGuardAndCookieTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-11-03T15:00:00Z"),
            ZoneId.of("America/Bogota"));

    private static SameOriginGuard guard(String... allowed) {
        return new SameOriginGuard(new PrestaLabProperties("America/Bogota",
                new PrestaLabProperties.ServiceHours(java.time.LocalTime.of(8, 0), java.time.LocalTime.of(17, 0)),
                new PrestaLabProperties.ClockSettings(null, java.time.LocalTime.of(9, 0)),
                new PrestaLabProperties.Cors(List.of(allowed))));
    }

    private static MockHttpServletRequest request(String origin, String host, String fetchSite) {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/auth/refresh");
        if (origin != null) {
            request.addHeader("Origin", origin);
        }
        if (host != null) {
            request.addHeader("Host", host);
        }
        if (fetchSite != null) {
            request.addHeader("Sec-Fetch-Site", fetchSite);
        }
        return request;
    }

    @Test
    void allowsSameHostOriginRequestsWithoutBrowserHeadersAndSameOriginFetches() {
        assertThatCode(() -> guard().check(request("https://prestalab.app", "prestalab.app", null))).doesNotThrowAnyException();
        assertThatCode(() -> guard().check(request("http://localhost:8080", "localhost:8080", null))).doesNotThrowAnyException();
        assertThatCode(() -> guard().check(request(null, null, null))).doesNotThrowAnyException();
        assertThatCode(() -> guard().check(request(null, null, "same-origin"))).doesNotThrowAnyException();
        assertThatCode(() -> guard().check(request(null, null, "none"))).doesNotThrowAnyException();
    }

    @Test
    void allowsAConfiguredCorsOrigin() {
        assertThatCode(() -> guard("http://localhost:4200")
                .check(request("http://localhost:4200", "localhost:8080", "same-site"))).doesNotThrowAnyException();
    }

    @Test
    void rejectsForeignOriginsAndCrossSiteFetchesWith403AccessDenied() {
        for (MockHttpServletRequest request : List.of(
                request("https://evil.example", "prestalab.app", null),
                request("null", "prestalab.app", null),
                request("not a uri", "prestalab.app", null),
                request("https://prestalab.app", null, null),
                request(null, "prestalab.app", "cross-site"),
                request(null, "prestalab.app", "same-site"))) {
            assertThatThrownBy(() -> guard().check(request)).isInstanceOf(ForbiddenOperationException.class)
                    .extracting(e -> ((ForbiddenOperationException) e).getCode()).isEqualTo(ErrorCode.ACCESS_DENIED);
        }
    }

    @Test
    void cookieIsHttpOnlySecureStrictOnTheAuthPathAndExpiresWithTheToken() {
        RefreshCookieFactory factory = new RefreshCookieFactory(
                AuthProperties.of(new AuthProperties.RegisterRateLimit(10, Duration.ofMinutes(15)), false), CLOCK);

        ResponseCookie cookie = factory.issue("abc", LocalDateTime.of(2026, 11, 3, 10, 30));

        assertThat(cookie.getName()).isEqualTo("prestalab_rt");
        assertThat(cookie.getValue()).isEqualTo("abc");
        assertThat(cookie.isHttpOnly()).isTrue();
        assertThat(cookie.isSecure()).isTrue();
        assertThat(cookie.getSameSite()).isEqualTo("Strict");
        assertThat(cookie.getPath()).isEqualTo("/api/auth");
        assertThat(cookie.getMaxAge()).isEqualTo(Duration.ofMinutes(30));
    }

    @Test
    void clearedCookieHasMaxAgeZeroAndNeverAnEmptyOrNegativeLifetimeOnExpiredTokens() {
        AuthProperties devProps = new AuthProperties(
                new AuthProperties.RegisterRateLimit(10, Duration.ofMinutes(15)), false, Duration.ofMinutes(15),
                Duration.ofMinutes(30), Duration.ofSeconds(30),
                new AuthProperties.SessionMaxLifetime(Duration.ofHours(1), Duration.ofHours(8), Duration.ofHours(8)),
                false);
        RefreshCookieFactory factory = new RefreshCookieFactory(devProps, CLOCK);

        ResponseCookie cleared = factory.clear();
        ResponseCookie past = factory.issue("x", LocalDateTime.of(2026, 11, 3, 9, 0));

        assertThat(cleared.getValue()).isEmpty();
        assertThat(cleared.getMaxAge()).isEqualTo(Duration.ZERO);
        assertThat(cleared.isHttpOnly()).isTrue();
        assertThat(cleared.getPath()).isEqualTo("/api/auth");
        assertThat(past.getMaxAge()).isEqualTo(Duration.ZERO);
        assertThat(past.isSecure()).isFalse();
    }
}
