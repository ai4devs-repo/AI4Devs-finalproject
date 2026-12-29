package co.prestalab.auth.entity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import co.prestalab.auth.domain.SessionRevokeReason;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Arrays;
import org.junit.jupiter.api.Test;

class RefreshTokenTest {

    private static final String HASH = "$2a$10$abcdefghijklmnopqrstuuJ7d0O7q7JcQ0vF1m8m8m8m8m8m8m8m8";
    private static final Duration REFRESH_TTL = Duration.ofMinutes(30);
    private static final Duration STUDENT_LIFETIME = Duration.ofHours(1);
    private static final LocalDateTime LOGIN = LocalDateTime.of(2026, 11, 10, 9, 0, 0, 700_000_000);

    private static User student() {
        return User.registerStudent("Ana", "ana@institucion.edu", HASH);
    }

    private static byte[] hash(int seed) {
        byte[] h = new byte[RefreshToken.TOKEN_HASH_LENGTH];
        Arrays.fill(h, (byte) seed);
        return h;
    }

    @Test
    void openFixesSlidingExpiryAndMaxLifetimeTruncatedToSeconds() {
        RefreshToken token = RefreshToken.open(student(), hash(1), LOGIN, REFRESH_TTL, STUDENT_LIFETIME);

        assertThat(token.getSessionExpiresAt()).isEqualTo(LocalDateTime.of(2026, 11, 10, 10, 0, 0));
        assertThat(token.getExpiresAt()).isEqualTo(LocalDateTime.of(2026, 11, 10, 9, 30, 0));
        assertThat(token.getRotationCount()).isZero();
        assertThat(token.getPreviousTokenHash()).isNull();
        assertThat(token.getLastRotatedAt()).isNull();
        assertThat(token.isRevoked()).isFalse();
        assertThat(token.isUsableAt(LOGIN.plusMinutes(29))).isTrue();
        assertThat(token.isExpiredAt(LOGIN.plusMinutes(30))).isTrue();
    }

    @Test
    void slidingExpiryNeverExceedsTheMaxLifetime() {
        RefreshToken token = RefreshToken.open(student(), hash(1), LOGIN, Duration.ofHours(2), STUDENT_LIFETIME);

        assertThat(token.getExpiresAt()).isEqualTo(token.getSessionExpiresAt());
    }

    @Test
    void openRejectsInvalidInput() {
        User disabled = student();
        disabled.softDelete(Clock.fixed(Instant.parse("2026-11-10T14:00:00Z"), ZoneId.of("America/Bogota")));

        assertThatThrownBy(() -> RefreshToken.open(disabled, hash(1), LOGIN, REFRESH_TTL, STUDENT_LIFETIME))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> RefreshToken.open(student(), new byte[31], LOGIN, REFRESH_TTL, STUDENT_LIFETIME))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("32 bytes");
        assertThatThrownBy(() -> RefreshToken.open(student(), hash(1), LOGIN, Duration.ZERO, STUDENT_LIFETIME))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> RefreshToken.open(student(), hash(1), LOGIN, REFRESH_TTL, Duration.ofMinutes(-1)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rotateKeepsThePreviousHashAndSlidesTheExpiryUpToTheMaxLifetime() {
        RefreshToken token = RefreshToken.open(student(), hash(1), LOGIN, REFRESH_TTL, STUDENT_LIFETIME);

        token.rotate(hash(2), LOGIN.plusMinutes(20), REFRESH_TTL);
        assertThat(token.getTokenHash()).isEqualTo(hash(2));
        assertThat(token.getPreviousTokenHash()).isEqualTo(hash(1));
        assertThat(token.getRotationCount()).isEqualTo(1);
        assertThat(token.getLastRotatedAt()).isEqualTo(LocalDateTime.of(2026, 11, 10, 9, 20, 0));
        assertThat(token.getLastActivityAt()).isEqualTo(token.getLastRotatedAt());
        assertThat(token.getExpiresAt()).isEqualTo(LocalDateTime.of(2026, 11, 10, 9, 50, 0));

        token.rotate(hash(3), LOGIN.plusMinutes(45), REFRESH_TTL);
        assertThat(token.getPreviousTokenHash()).isEqualTo(hash(2));
        assertThat(token.getRotationCount()).isEqualTo(2);
        // 9:45 + 30 min superaria la hora maxima (10:00): se recorta.
        assertThat(token.getExpiresAt()).isEqualTo(token.getSessionExpiresAt());
    }

    @Test
    void rotateRejectsTheSameHashAnExpiredOrARevokedSession() {
        RefreshToken token = RefreshToken.open(student(), hash(1), LOGIN, REFRESH_TTL, STUDENT_LIFETIME);

        assertThatThrownBy(() -> token.rotate(hash(1), LOGIN.plusMinutes(1), REFRESH_TTL))
                .isInstanceOf(IllegalArgumentException.class);
        // RN-SH09.2: 31 min sin rotar, la sesion vencio por inactividad.
        assertThatThrownBy(() -> token.rotate(hash(2), LOGIN.plusMinutes(31), REFRESH_TTL))
                .isInstanceOf(IllegalStateException.class);

        token.revoke(SessionRevokeReason.LOGOUT, LOGIN.plusMinutes(5), null);
        assertThatThrownBy(() -> token.rotate(hash(2), LOGIN.plusMinutes(6), REFRESH_TTL))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void revokeAppliesTheRulesOfRevokedBy() {
        assertThatThrownBy(() -> open().revoke(SessionRevokeReason.LOGOUT, LOGIN, 7L))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> open().revoke(SessionRevokeReason.REPLACED, LOGIN, 7L))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> open().revoke(SessionRevokeReason.CLOSED_BY_ADMIN, LOGIN, null))
                .isInstanceOf(IllegalArgumentException.class);

        RefreshToken closed = open();
        closed.revoke(SessionRevokeReason.CLOSED_BY_ADMIN, LOGIN.plusMinutes(3), 7L);
        assertThat(closed.getRevokedBy()).isEqualTo(7L);
        assertThat(closed.getRevokedAt()).isEqualTo(LocalDateTime.of(2026, 11, 10, 9, 3, 0));
        assertThat(closed.isUsableAt(LOGIN.plusMinutes(4))).isFalse();

        RefreshToken disabledOutside = open();
        disabledOutside.revoke(SessionRevokeReason.ACCOUNT_DISABLED, LOGIN, null);
        assertThat(disabledOutside.getRevokedBy()).isNull();

        assertThatThrownBy(() -> closed.revoke(SessionRevokeReason.LOGOUT, LOGIN.plusMinutes(5), null))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void expiredOnlyForASessionThatAlreadyExpired() {
        RefreshToken token = open();

        assertThatThrownBy(() -> token.revoke(SessionRevokeReason.EXPIRED, LOGIN.plusMinutes(29), null))
                .isInstanceOf(IllegalStateException.class);
        token.revoke(SessionRevokeReason.EXPIRED, LOGIN.plusMinutes(30), null);
        assertThat(token.getRevokeReason()).isEqualTo(SessionRevokeReason.EXPIRED);
    }

    @Test
    void hashesAreDefensiveCopies() {
        byte[] original = hash(1);
        RefreshToken token = RefreshToken.open(student(), original, LOGIN, REFRESH_TTL, STUDENT_LIFETIME);

        original[0] = 99;
        token.getTokenHash()[1] = 99;

        assertThat(token.getTokenHash()).isEqualTo(hash(1));
    }

    private static RefreshToken open() {
        return RefreshToken.open(student(), hash(1), LOGIN, REFRESH_TTL, STUDENT_LIFETIME);
    }
}
