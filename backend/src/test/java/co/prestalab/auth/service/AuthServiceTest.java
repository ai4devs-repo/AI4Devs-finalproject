package co.prestalab.auth.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import co.prestalab.auth.domain.LoginFailureReason;
import co.prestalab.auth.domain.RefreshTokenCodec;
import co.prestalab.auth.domain.SessionRevokeReason;
import co.prestalab.auth.dto.LoginRequest;
import co.prestalab.auth.dto.UserResponse;
import co.prestalab.auth.entity.RefreshToken;
import co.prestalab.auth.entity.User;
import co.prestalab.auth.exception.InvalidCredentialsException;
import co.prestalab.auth.mapper.UserMapperImpl;
import co.prestalab.auth.repository.RefreshTokenRepository;
import co.prestalab.auth.repository.UserRepository;
import co.prestalab.auth.security.AccessTokenIssuer;
import co.prestalab.auth.security.AuthProperties;
import co.prestalab.shared.exception.ErrorCode;
import co.prestalab.shared.exception.UnauthorizedException;
import co.prestalab.shared.security.Role;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(MockitoExtension.class)
class AuthServiceTest {

    private static final ZoneId BOGOTA = ZoneId.of("America/Bogota");
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-11-03T15:00:00Z"), BOGOTA);
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 11, 3, 10, 0);
    private static final String EMAIL = "ana@institucion.edu";
    private static final String STORED_HASH = "$2a$10$storedstoredstoredstoredstoredstoredstoredstoredstoredstor";
    private static final String DUMMY_HASH = "$2a$10$dummydummydummydummydummydummydummydummydummydummydummyd";

    @Mock
    private UserRepository users;
    @Mock
    private RefreshTokenRepository refreshTokens;
    @Mock
    private PasswordEncoder passwordEncoder;
    @Mock
    private AccessTokenIssuer accessTokens;

    private AuthService service;

    @BeforeEach
    void setUp() {
        when(passwordEncoder.encode(anyString())).thenReturn(DUMMY_HASH);
        service = new AuthService(users, refreshTokens, passwordEncoder, accessTokens,
                AuthProperties.of(new AuthProperties.RegisterRateLimit(10, Duration.ofMinutes(15)), false),
                new UserMapperImpl(), CLOCK);
        lenient().when(refreshTokens.saveAndFlush(any(RefreshToken.class))).thenAnswer(call -> {
            RefreshToken token = call.getArgument(0);
            if (token.getId() == null) {
                ReflectionTestUtils.setField(token, "id", 99L);
            }
            return token;
        });
        lenient().when(accessTokens.issue(any(), any(), any(), any())).thenReturn(
                new AccessTokenIssuer.IssuedToken("jwt-value", CLOCK.instant().plus(Duration.ofMinutes(15))));
    }

    private static User user(Role role) {
        User user = User.provision("Ana Pérez", EMAIL, STORED_HASH, role);
        ReflectionTestUtils.setField(user, "id", 7L);
        return user;
    }

    private static RefreshToken session(User user, String rawToken, LocalDateTime openedAt) {
        RefreshToken token = RefreshToken.open(user, RefreshTokenCodec.hash(rawToken), openedAt,
                Duration.ofMinutes(30), Duration.ofHours(1));
        ReflectionTestUtils.setField(token, "id", 50L);
        ReflectionTestUtils.setField(token, "createdAt", openedAt);
        return token;
    }

    private static LoginRequest login(String email, String password) {
        return new LoginRequest(email, password, null);
    }

    private void stubValidLogin(User user) {
        when(users.findByEmailAndDeletedAtIsNull(EMAIL)).thenReturn(Optional.of(user));
        when(passwordEncoder.matches("Clave2024", STORED_HASH)).thenReturn(true);
        when(users.findActiveByIdForUpdate(7L)).thenReturn(Optional.of(user));
    }

    // ---------------------------------------------------------------- login

    @Test
    void loginCreatesASessionWithTheStudentLifetimeAndReturnsTheTokens() {
        User user = user(Role.ESTUDIANTE);
        stubValidLogin(user);
        when(refreshTokens.findOpenByUserIdForUpdate(7L)).thenReturn(Optional.empty());

        AuthService.SessionTokens tokens = service.login(login("  ANA@Institucion.edu ", "Clave2024"));

        ArgumentCaptor<RefreshToken> saved = ArgumentCaptor.forClass(RefreshToken.class);
        verify(refreshTokens).saveAndFlush(saved.capture());
        assertThat(saved.getValue().getSessionExpiresAt()).isEqualTo(NOW.plusHours(1));
        assertThat(saved.getValue().getExpiresAt()).isEqualTo(NOW.plusMinutes(30));
        assertThat(saved.getValue().getUserId()).isEqualTo(7L);
        // El hash guardado es el del token que sale en la cookie; el token en claro no se guarda.
        assertThat(saved.getValue().getTokenHash()).isEqualTo(RefreshTokenCodec.hash(tokens.refreshToken()));
        assertThat(tokens.refreshExpiresAt()).isEqualTo(NOW.plusMinutes(30));
        assertThat(tokens.response().accessToken()).isEqualTo("jwt-value");
        assertThat(tokens.response().tokenType()).isEqualTo("Bearer");
        assertThat(tokens.response().expiresAt().toString()).isEqualTo("2026-11-03T10:15-05:00");
        assertThat(tokens.response().sessionExpiresAt().toString()).isEqualTo("2026-11-03T11:00-05:00");
        assertThat(tokens.response().user().role()).isEqualTo(Role.ESTUDIANTE);
        assertThat(tokens.response().user().fullName()).isEqualTo("Ana Pérez");
        assertThat(tokens.toString()).doesNotContain(tokens.refreshToken());
        assertThat(tokens.response().toString()).doesNotContain("jwt-value");
    }

    @Test
    void loginGivesStaffEightHoursAndAdminEightHours() {
        for (Role role : new Role[] {Role.ENCARGADO, Role.ADMIN}) {
            User user = user(role);
            stubValidLogin(user);
            when(refreshTokens.findOpenByUserIdForUpdate(7L)).thenReturn(Optional.empty());

            AuthService.SessionTokens tokens = service.login(login(EMAIL, "Clave2024"));

            assertThat(tokens.response().sessionExpiresAt().toLocalDateTime()).isEqualTo(NOW.plusHours(8));
        }
    }

    @Test
    void loginDisplacesAnotherLiveSessionBeforeInsertingTheNewOne() {
        User user = user(Role.ENCARGADO);
        stubValidLogin(user);
        RefreshToken previous = session(user, "token-anterior", NOW.minusMinutes(10));
        when(refreshTokens.findOpenByUserIdForUpdate(7L)).thenReturn(Optional.of(previous));

        service.login(login(EMAIL, "Clave2024"));

        assertThat(previous.getRevokeReason()).isEqualTo(SessionRevokeReason.REPLACED);
        assertThat(previous.getRevokedAt()).isEqualTo(NOW);
        // flush de la revocacion antes de insertar: uk_refresh_tokens_active_user admite una sola abierta.
        InOrder order = inOrder(refreshTokens);
        order.verify(refreshTokens).saveAndFlush(previous);
        order.verify(refreshTokens).saveAndFlush(org.mockito.ArgumentMatchers.argThat(
                (RefreshToken token) -> token != previous));
    }

    @Test
    void loginClosesAnExpiredOpenSessionAsExpiredNotReplaced() {
        User user = user(Role.ESTUDIANTE);
        stubValidLogin(user);
        RefreshToken stale = session(user, "token-viejo", NOW.minusMinutes(45));
        when(refreshTokens.findOpenByUserIdForUpdate(7L)).thenReturn(Optional.of(stale));

        service.login(login(EMAIL, "Clave2024"));

        assertThat(stale.getRevokeReason()).isEqualTo(SessionRevokeReason.EXPIRED);
    }

    @Test
    void loginWithAWrongPasswordFailsWithTheGenericErrorAndCreatesNothing() {
        when(users.findByEmailAndDeletedAtIsNull(EMAIL)).thenReturn(Optional.of(user(Role.ESTUDIANTE)));
        when(passwordEncoder.matches("incorrecta", STORED_HASH)).thenReturn(false);

        assertThatThrownBy(() -> service.login(login(EMAIL, "incorrecta")))
                .isInstanceOfSatisfying(InvalidCredentialsException.class, ex -> {
                    assertThat(ex.getCode()).isEqualTo(ErrorCode.INVALID_CREDENTIALS);
                    assertThat(ex.getMessage()).isEqualTo("Credenciales inválidas");
                    assertThat(ex.getReason()).isEqualTo(LoginFailureReason.BAD_PASSWORD);
                    assertThat(ex.getProperties()).isEmpty();
                });
        verify(refreshTokens, never()).saveAndFlush(any());
        verify(users, never()).findActiveByIdForUpdate(any());
    }

    @Test
    void loginWithAnUnknownOrDisabledEmailComparesAgainstTheDummyHashAndGivesTheSameError() {
        when(users.findByEmailAndDeletedAtIsNull("nadie@institucion.edu")).thenReturn(Optional.empty());
        when(passwordEncoder.matches("cualquiera1", DUMMY_HASH)).thenReturn(false);

        assertThatThrownBy(() -> service.login(login("nadie@institucion.edu", "cualquiera1")))
                .isInstanceOfSatisfying(InvalidCredentialsException.class, ex -> {
                    assertThat(ex.getCode()).isEqualTo(ErrorCode.INVALID_CREDENTIALS);
                    assertThat(ex.getMessage()).isEqualTo("Credenciales inválidas");
                    assertThat(ex.getReason()).isEqualTo(LoginFailureReason.UNKNOWN_EMAIL);
                });
        // Siempre hay una comparacion BCrypt: tiempos equivalentes aunque el correo no exista.
        verify(passwordEncoder).matches("cualquiera1", DUMMY_HASH);
    }

    @Test
    void loginWhenTheAccountIsDisabledBetweenReadAndLockGivesTheGenericError() {
        User user = user(Role.ESTUDIANTE);
        when(users.findByEmailAndDeletedAtIsNull(EMAIL)).thenReturn(Optional.of(user));
        when(passwordEncoder.matches("Clave2024", STORED_HASH)).thenReturn(true);
        when(users.findActiveByIdForUpdate(7L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.login(login(EMAIL, "Clave2024")))
                .isInstanceOfSatisfying(InvalidCredentialsException.class,
                        ex -> assertThat(ex.getReason()).isEqualTo(LoginFailureReason.ACCOUNT_DISABLED));
        verify(refreshTokens, never()).saveAndFlush(any());
    }

    // ---------------------------------------------------------------- refresh

    private String rawToken = "token-vigente";

    private RefreshToken liveSession(User user) {
        RefreshToken token = session(user, rawToken, NOW.minusMinutes(5));
        when(refreshTokens.findByTokenHashForUpdate(RefreshTokenCodec.hash(rawToken))).thenReturn(Optional.of(token));
        return token;
    }

    private void assertRefreshFails(ErrorCode code) {
        assertThatThrownBy(() -> service.refresh(rawToken)).isInstanceOf(UnauthorizedException.class)
                .extracting(e -> ((UnauthorizedException) e).getCode()).isEqualTo(code);
    }

    @Test
    void refreshRotatesTheTokenAndSlidesTheExpiry() {
        User user = user(Role.ESTUDIANTE);
        RefreshToken token = liveSession(user);
        when(users.findById(7L)).thenReturn(Optional.of(user));
        byte[] before = token.getTokenHash();

        AuthService.SessionTokens tokens = service.refresh(rawToken);

        assertThat(token.getPreviousTokenHash()).isEqualTo(before);
        assertThat(token.getTokenHash()).isEqualTo(RefreshTokenCodec.hash(tokens.refreshToken()))
                .isNotEqualTo(before);
        assertThat(token.getRotationCount()).isEqualTo(1);
        assertThat(token.getExpiresAt()).isEqualTo(NOW.plusMinutes(30));
        assertThat(tokens.refreshExpiresAt()).isEqualTo(NOW.plusMinutes(30));
        assertThat(tokens.response().user().id()).isEqualTo(7L);
        verify(refreshTokens).saveAndFlush(token);
    }

    @Test
    void refreshSlidingNeverExceedsTheSessionMaxLifetime() {
        User user = user(Role.ESTUDIANTE);
        RefreshToken token = session(user, rawToken, NOW.minusMinutes(50));
        when(refreshTokens.findByTokenHashForUpdate(RefreshTokenCodec.hash(rawToken))).thenReturn(Optional.of(token));
        // abierta 50 min atras: expires_at = 10:10 con 1 h de vida maxima = 10:10 (min de 10:10 y 10:10)
        ReflectionTestUtils.setField(token, "expiresAt", NOW.plusMinutes(5));
        when(users.findById(7L)).thenReturn(Optional.of(user));

        AuthService.SessionTokens tokens = service.refresh(rawToken);

        assertThat(tokens.refreshExpiresAt()).isEqualTo(NOW.plusMinutes(10));
    }

    @Test
    void refreshWithoutACookieIsSessionExpired() {
        rawToken = null;

        assertRefreshFails(ErrorCode.SESSION_EXPIRED);
        verify(refreshTokens, never()).findByTokenHashForUpdate(any());
    }

    @Test
    void refreshWithAnUnknownTokenIsSessionExpired() {
        when(refreshTokens.findByTokenHashForUpdate(any())).thenReturn(Optional.empty());
        when(refreshTokens.findByPreviousTokenHashForUpdate(any())).thenReturn(Optional.empty());

        assertRefreshFails(ErrorCode.SESSION_EXPIRED);
        verify(refreshTokens, never()).saveAndFlush(any());
    }

    @Test
    void refreshWithAnAlreadyRotatedTokenRevokesTheSessionAsReuse() {
        User user = user(Role.ESTUDIANTE);
        RefreshToken token = session(user, rawToken, NOW.minusMinutes(5));
        when(refreshTokens.findByTokenHashForUpdate(any())).thenReturn(Optional.empty());
        when(refreshTokens.findByPreviousTokenHashForUpdate(RefreshTokenCodec.hash(rawToken)))
                .thenReturn(Optional.of(token));

        assertRefreshFails(ErrorCode.SESSION_EXPIRED);

        assertThat(token.getRevokeReason()).isEqualTo(SessionRevokeReason.REUSE_DETECTED);
        verify(refreshTokens).saveAndFlush(token);
    }

    @Test
    void refreshWithARotatedTokenOfAnAlreadyReplacedSessionReportsReplaced() {
        User user = user(Role.ESTUDIANTE);
        RefreshToken token = session(user, rawToken, NOW.minusMinutes(5));
        token.revoke(SessionRevokeReason.REPLACED, NOW.minusMinutes(1), null);
        when(refreshTokens.findByTokenHashForUpdate(any())).thenReturn(Optional.empty());
        when(refreshTokens.findByPreviousTokenHashForUpdate(any())).thenReturn(Optional.of(token));

        assertRefreshFails(ErrorCode.SESSION_REPLACED);
        verify(refreshTokens, never()).saveAndFlush(any());
    }

    @Test
    void refreshOfAReplacedSessionIsSessionReplaced() {
        RefreshToken token = liveSession(user(Role.ESTUDIANTE));
        token.revoke(SessionRevokeReason.REPLACED, NOW.minusMinutes(1), null);

        assertRefreshFails(ErrorCode.SESSION_REPLACED);
    }

    @Test
    void refreshOfASessionClosedByAnAdminOrByAccountDisabledIsInvalidated() {
        RefreshToken token = liveSession(user(Role.ESTUDIANTE));
        token.revoke(SessionRevokeReason.CLOSED_BY_ADMIN, NOW.minusMinutes(1), 1L);

        assertRefreshFails(ErrorCode.SESSION_INVALIDATED);
    }

    @Test
    void refreshOfALoggedOutSessionIsSessionExpired() {
        RefreshToken token = liveSession(user(Role.ESTUDIANTE));
        token.revoke(SessionRevokeReason.LOGOUT, NOW.minusMinutes(1), null);

        assertRefreshFails(ErrorCode.SESSION_EXPIRED);
    }

    @Test
    void refreshOfADeletedAccountRevokesTheSessionAndIsInvalidated() {
        User user = user(Role.ESTUDIANTE);
        RefreshToken token = liveSession(user);
        user.softDelete(CLOCK);
        when(users.findById(7L)).thenReturn(Optional.of(user));

        assertRefreshFails(ErrorCode.SESSION_INVALIDATED);

        assertThat(token.getRevokeReason()).isEqualTo(SessionRevokeReason.ACCOUNT_DISABLED);
        assertThat(token.getRevokedBy()).isNull();
        verify(refreshTokens).saveAndFlush(token);
    }

    @Test
    void refreshOfAnInactiveSessionRevokesItAsExpired() {
        User user = user(Role.ESTUDIANTE);
        RefreshToken token = session(user, rawToken, NOW.minusMinutes(40));
        when(refreshTokens.findByTokenHashForUpdate(any())).thenReturn(Optional.of(token));
        when(users.findById(7L)).thenReturn(Optional.of(user));

        assertRefreshFails(ErrorCode.SESSION_EXPIRED);

        assertThat(token.getRevokeReason()).isEqualTo(SessionRevokeReason.EXPIRED);
        verify(refreshTokens).saveAndFlush(token);
    }

    // ---------------------------------------------------------------- logout

    @Test
    void logoutRevokesTheSessionWithLogout() {
        RefreshToken token = liveSession(user(Role.ESTUDIANTE));

        service.logout(rawToken);

        assertThat(token.getRevokeReason()).isEqualTo(SessionRevokeReason.LOGOUT);
        assertThat(token.getRevokedAt()).isEqualTo(NOW);
        verify(refreshTokens).saveAndFlush(token);
    }

    @Test
    void logoutIsIdempotentWithoutCookieUnknownTokenOrClosedSession() {
        service.logout(null);
        service.logout("   ");
        when(refreshTokens.findByTokenHashForUpdate(any())).thenReturn(Optional.empty());
        service.logout("desconocido");
        RefreshToken closed = session(user(Role.ESTUDIANTE), "cerrado", NOW.minusMinutes(5));
        closed.revoke(SessionRevokeReason.REPLACED, NOW.minusMinutes(2), null);
        when(refreshTokens.findByTokenHashForUpdate(RefreshTokenCodec.hash("cerrado")))
                .thenReturn(Optional.of(closed));
        service.logout("cerrado");

        assertThat(closed.getRevokeReason()).isEqualTo(SessionRevokeReason.REPLACED);
        verify(refreshTokens, never()).saveAndFlush(any());
    }

    // ---------------------------------------------------------------- me

    @Test
    void meReturnsTheAccountWithoutSensitiveData() {
        when(users.findByIdAndDeletedAtIsNull(7L)).thenReturn(Optional.of(user(Role.ADMIN)));

        UserResponse response = service.me(7L);

        assertThat(response).isEqualTo(new UserResponse(7L, "Ana Pérez", EMAIL, Role.ADMIN));
    }

    @Test
    void meOfADeletedAccountIsSessionInvalidated() {
        when(users.findByIdAndDeletedAtIsNull(7L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.me(7L)).isInstanceOf(UnauthorizedException.class)
                .extracting(e -> ((UnauthorizedException) e).getCode()).isEqualTo(ErrorCode.SESSION_INVALIDATED);
    }
}
