package co.prestalab.auth.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDateTime;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class SessionAccessPolicyTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 11, 3, 10, 0);
    private static final LocalDateTime LATER = NOW.plusMinutes(30);

    @Test
    void openAndUnexpiredSessionIsActive() {
        assertThat(SessionAccessPolicy.evaluate(null, null, LATER, false, false, NOW)).isEqualTo(SessionVerdict.ACTIVE);
    }

    @Test
    void sessionAtOrPastItsMaxLifetimeIsExpired() {
        assertThat(SessionAccessPolicy.evaluate(null, null, NOW, false, false, NOW)).isEqualTo(SessionVerdict.EXPIRED);
        assertThat(SessionAccessPolicy.evaluate(null, null, NOW.minusSeconds(1), false, false, NOW))
                .isEqualTo(SessionVerdict.EXPIRED);
    }

    @Test
    void deletedSessionRowIsExpired() {
        assertThat(SessionAccessPolicy.evaluate(null, null, LATER, true, false, NOW)).isEqualTo(SessionVerdict.EXPIRED);
    }

    @Test
    void deletedAccountIsInvalidatedEvenIfTheSessionWasNeverRevoked() {
        assertThat(SessionAccessPolicy.evaluate(null, null, LATER, false, true, NOW))
                .isEqualTo(SessionVerdict.INVALIDATED);
    }

    @Test
    void deletedAccountWinsOverAnyRevocationReason() {
        assertThat(SessionAccessPolicy.evaluate(NOW, SessionRevokeReason.LOGOUT, LATER, false, true, NOW))
                .isEqualTo(SessionVerdict.INVALIDATED);
    }

    @ParameterizedTest
    @CsvSource({
            "ACCOUNT_DISABLED,INVALIDATED", "CLOSED_BY_ADMIN,INVALIDATED", "REPLACED,REPLACED",
            "LOGOUT,EXPIRED", "EXPIRED,EXPIRED", "REUSE_DETECTED,EXPIRED"})
    void revokedSessionMapsItsInternalReasonToTheVisibleVerdict(SessionRevokeReason reason, SessionVerdict expected) {
        assertThat(SessionAccessPolicy.evaluate(NOW, reason, LATER, false, false, NOW)).isEqualTo(expected);
        assertThat(SessionAccessPolicy.verdictFor(reason)).isEqualTo(expected);
    }

    @Test
    void revokedWithoutReasonIsExpired() {
        assertThat(SessionAccessPolicy.verdictFor(null)).isEqualTo(SessionVerdict.EXPIRED);
    }
}
