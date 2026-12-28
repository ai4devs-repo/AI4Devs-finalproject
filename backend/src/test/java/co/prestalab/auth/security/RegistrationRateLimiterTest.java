package co.prestalab.auth.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import co.prestalab.shared.exception.TooManyRequestsException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class RegistrationRateLimiterTest {

    private static final Instant START = Instant.parse("2026-11-10T14:00:00Z");

    private final AtomicReference<Instant> now = new AtomicReference<>(START);
    private RegistrationRateLimiter limiter;

    private final Clock clock = new Clock() {
        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now.get();
        }
    };

    @BeforeEach
    void setUp() {
        limiter = new RegistrationRateLimiter(clock, new AuthProperties(
                new AuthProperties.RegisterRateLimit(10, Duration.ofMinutes(15)), false));
    }

    private long retryAfterOf(String origin) {
        return ((TooManyRequestsException) org.junit.jupiter.api.Assertions.assertThrows(
                TooManyRequestsException.class, () -> limiter.checkAndRecord(origin))).getRetryAfterSeconds();
    }

    @Test
    void allowsTheConfiguredNumberOfAttemptsAndRejectsTheNext() {
        for (int i = 0; i < 10; i++) {
            limiter.checkAndRecord("1.1.1.1");
        }

        assertThat(retryAfterOf("1.1.1.1")).isEqualTo(900);
    }

    @Test
    void retryAfterShrinksAsTheFixedWindowRunsOut() {
        for (int i = 0; i < 10; i++) {
            limiter.checkAndRecord("1.1.1.1");
        }
        now.set(START.plusSeconds(300).plusMillis(400));

        assertThat(retryAfterOf("1.1.1.1")).isEqualTo(600);
    }

    @Test
    void theWindowStartsAtTheFirstAttemptAndDoesNotSlide() {
        limiter.checkAndRecord("1.1.1.1");
        now.set(START.plus(Duration.ofMinutes(14)));
        for (int i = 0; i < 9; i++) {
            limiter.checkAndRecord("1.1.1.1");
        }

        assertThat(retryAfterOf("1.1.1.1")).isEqualTo(60);
    }

    @Test
    void resetsTheCounterWhenTheWindowEnds() {
        for (int i = 0; i < 10; i++) {
            limiter.checkAndRecord("1.1.1.1");
        }
        now.set(START.plus(Duration.ofMinutes(15)));

        assertThatCode(() -> {
            for (int i = 0; i < 10; i++) {
                limiter.checkAndRecord("1.1.1.1");
            }
        }).doesNotThrowAnyException();
        assertThatThrownBy(() -> limiter.checkAndRecord("1.1.1.1")).isInstanceOf(TooManyRequestsException.class);
    }

    @Test
    void stillBlockedOneSecondBeforeTheWindowEnds() {
        for (int i = 0; i < 10; i++) {
            limiter.checkAndRecord("1.1.1.1");
        }
        now.set(START.plus(Duration.ofMinutes(15)).minusSeconds(1));

        assertThat(retryAfterOf("1.1.1.1")).isEqualTo(1);
    }

    @Test
    void originsAreIndependent() {
        for (int i = 0; i < 10; i++) {
            limiter.checkAndRecord("1.1.1.1");
        }

        assertThatCode(() -> limiter.checkAndRecord("2.2.2.2")).doesNotThrowAnyException();
    }

    @Test
    void rejectedAttemptsDoNotExtendTheBlock() {
        for (int i = 0; i < 10; i++) {
            limiter.checkAndRecord("1.1.1.1");
        }
        for (int i = 0; i < 5; i++) {
            retryAfterOf("1.1.1.1");
        }
        now.set(START.plus(Duration.ofMinutes(15)));

        assertThatCode(() -> limiter.checkAndRecord("1.1.1.1")).doesNotThrowAnyException();
    }
}
