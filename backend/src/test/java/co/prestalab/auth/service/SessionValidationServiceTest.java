package co.prestalab.auth.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

import co.prestalab.auth.domain.SessionRevokeReason;
import co.prestalab.auth.repository.RefreshTokenRepository;
import co.prestalab.auth.repository.RefreshTokenRepository.SessionStatusView;
import co.prestalab.shared.exception.ErrorCode;
import co.prestalab.shared.exception.UnauthorizedException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataAccessResourceFailureException;

@ExtendWith(MockitoExtension.class)
class SessionValidationServiceTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-11-03T15:00:00Z"), ZoneId.of("America/Bogota"));
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 11, 3, 10, 0);

    @Mock
    private RefreshTokenRepository refreshTokens;
    private SessionValidationService service;

    @BeforeEach
    void setUp() {
        service = new SessionValidationService(refreshTokens, CLOCK);
    }

    private static SessionStatusView status(LocalDateTime revokedAt, SessionRevokeReason reason,
            LocalDateTime sessionExpiresAt, LocalDateTime userDeletedAt) {
        return new SessionStatusView() {
            public LocalDateTime getRevokedAt() { return revokedAt; }
            public SessionRevokeReason getRevokeReason() { return reason; }
            public LocalDateTime getExpiresAt() { return NOW.plusMinutes(30); }
            public LocalDateTime getSessionExpiresAt() { return sessionExpiresAt; }
            public LocalDateTime getSessionDeletedAt() { return null; }
            public LocalDateTime getUserDeletedAt() { return userDeletedAt; }
        };
    }

    private void assertRejectedWith(ErrorCode code) {
        assertThatThrownBy(() -> service.requireActiveSession(5L, 7L))
                .isInstanceOf(UnauthorizedException.class)
                .extracting(e -> ((UnauthorizedException) e).getCode()).isEqualTo(code);
    }

    @Test
    void activeSessionPasses() {
        when(refreshTokens.findSessionStatus(5L, 7L))
                .thenReturn(Optional.of(status(null, null, NOW.plusHours(1), null)));

        service.requireActiveSession(5L, 7L);
    }

    @Test
    void missingSessionOrSessionOfAnotherUserIsExpired() {
        when(refreshTokens.findSessionStatus(5L, 7L)).thenReturn(Optional.empty());

        assertRejectedWith(ErrorCode.SESSION_EXPIRED);
    }

    @Test
    void deletedAccountIsInvalidated() {
        when(refreshTokens.findSessionStatus(5L, 7L))
                .thenReturn(Optional.of(status(null, null, NOW.plusHours(1), NOW.minusMinutes(1))));

        assertRejectedWith(ErrorCode.SESSION_INVALIDATED);
    }

    @Test
    void closedByAdminIsInvalidated() {
        when(refreshTokens.findSessionStatus(5L, 7L)).thenReturn(
                Optional.of(status(NOW, SessionRevokeReason.CLOSED_BY_ADMIN, NOW.plusHours(1), null)));

        assertRejectedWith(ErrorCode.SESSION_INVALIDATED);
    }

    @Test
    void replacedSessionIsReported() {
        when(refreshTokens.findSessionStatus(5L, 7L)).thenReturn(
                Optional.of(status(NOW, SessionRevokeReason.REPLACED, NOW.plusHours(1), null)));

        assertRejectedWith(ErrorCode.SESSION_REPLACED);
    }

    @Test
    void loggedOutSessionIsExpired() {
        when(refreshTokens.findSessionStatus(5L, 7L)).thenReturn(
                Optional.of(status(NOW, SessionRevokeReason.LOGOUT, NOW.plusHours(1), null)));

        assertRejectedWith(ErrorCode.SESSION_EXPIRED);
    }

    @Test
    void sessionPastItsMaxLifetimeIsExpired() {
        when(refreshTokens.findSessionStatus(5L, 7L))
                .thenReturn(Optional.of(status(null, null, NOW, null)));

        assertRejectedWith(ErrorCode.SESSION_EXPIRED);
    }

    @Test
    void failsClosedWhenTheDatabaseFails() {
        when(refreshTokens.findSessionStatus(5L, 7L)).thenThrow(new DataAccessResourceFailureException("down"));

        assertThatThrownBy(() -> service.requireActiveSession(5L, 7L))
                .isInstanceOf(DataAccessResourceFailureException.class);
    }

    @Test
    void errorCodeMappingCoversEveryVerdict() {
        assertThat(SessionValidationService.errorCodeOf(co.prestalab.auth.domain.SessionVerdict.INVALIDATED))
                .isEqualTo(ErrorCode.SESSION_INVALIDATED);
        assertThat(SessionValidationService.errorCodeOf(co.prestalab.auth.domain.SessionVerdict.REPLACED))
                .isEqualTo(ErrorCode.SESSION_REPLACED);
        assertThat(SessionValidationService.errorCodeOf(co.prestalab.auth.domain.SessionVerdict.EXPIRED))
                .isEqualTo(ErrorCode.SESSION_EXPIRED);
    }
}
