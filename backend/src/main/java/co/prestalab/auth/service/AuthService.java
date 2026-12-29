package co.prestalab.auth.service;

import co.prestalab.auth.domain.LoginFailureReason;
import co.prestalab.auth.domain.RefreshTokenCodec;
import co.prestalab.auth.domain.SessionAccessPolicy;
import co.prestalab.auth.domain.SessionRevokeReason;
import co.prestalab.auth.domain.SessionVerdict;
import co.prestalab.auth.dto.AuthResponse;
import co.prestalab.auth.dto.LoginRequest;
import co.prestalab.auth.dto.UserResponse;
import co.prestalab.auth.entity.RefreshToken;
import co.prestalab.auth.entity.User;
import co.prestalab.auth.exception.InvalidCredentialsException;
import co.prestalab.auth.mapper.UserMapper;
import co.prestalab.auth.repository.RefreshTokenRepository;
import co.prestalab.auth.repository.UserRepository;
import co.prestalab.auth.security.AccessTokenIssuer;
import co.prestalab.auth.security.AuthProperties;
import co.prestalab.shared.exception.ErrorCode;
import co.prestalab.shared.exception.UnauthorizedException;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Inicio de sesion, renovacion, cierre de sesion y perfil (HU-01b; ADR 2.6.1 a 2.6.4). Los hash de los refresh token
 * se calculan con SHA-256 y el token en claro solo existe en la respuesta (cookie). Ningun log lleva correos,
 * contrasenas ni tokens: el correo se registra como huella.
 *
 * <p>Orden de bloqueo (ADR 2.4): {@code users} y despues {@code refresh_tokens}. La renovacion solo bloquea filas de
 * {@code refresh_tokens} y lee la cuenta aparte, sin bloqueo.
 */
@Service
public class AuthService {

    private static final Logger log = LoggerFactory.getLogger(AuthService.class);

    private final UserRepository users;
    private final RefreshTokenRepository refreshTokens;
    private final PasswordEncoder passwordEncoder;
    private final AccessTokenIssuer accessTokens;
    private final AuthProperties properties;
    private final UserMapper mapper;
    private final Clock clock;
    /** Hash BCrypt de una contrasena aleatoria: se compara cuando el correo no existe para igualar tiempos. */
    private final String dummyPasswordHash;

    public AuthService(UserRepository users, RefreshTokenRepository refreshTokens, PasswordEncoder passwordEncoder,
            AccessTokenIssuer accessTokens, AuthProperties properties, UserMapper mapper, Clock clock) {
        this.users = users;
        this.refreshTokens = refreshTokens;
        this.passwordEncoder = passwordEncoder;
        this.accessTokens = accessTokens;
        this.properties = properties;
        this.mapper = mapper;
        this.clock = clock;
        this.dummyPasswordHash = passwordEncoder.encode(UUID.randomUUID().toString());
    }

    /** Sesion emitida: cuerpo de la respuesta y refresh token en claro para la cookie con su vencimiento. */
    public record SessionTokens(AuthResponse response, String refreshToken, LocalDateTime refreshExpiresAt) {

        @Override
        public String toString() {
            return "SessionTokens[<oculto>]";
        }
    }

    /**
     * Inicia sesion. Credenciales incorrectas, correo inexistente y cuenta dada de baja dan el mismo 401
     * {@code INVALID_CREDENTIALS}, con una comparacion BCrypt en todos los casos (tiempos equivalentes). Antes de
     * SH-10, una sesion vigente anterior se desplaza sin preguntar (REPLACED, A-4) y se confirma (flush) antes de
     * insertar la nueva por {@code uk_refresh_tokens_active_user}.
     *
     * @throws InvalidCredentialsException credenciales no validas
     */
    @Transactional
    public SessionTokens login(LoginRequest request) {
        String email = User.normalizeEmail(request.email());
        User candidate = users.findByEmailAndDeletedAtIsNull(email).orElse(null);
        String hash = candidate == null ? dummyPasswordHash : candidate.getPasswordHash();
        boolean passwordMatches = passwordEncoder.matches(request.password(), hash);
        if (candidate == null) {
            throw loginFailed(LoginFailureReason.UNKNOWN_EMAIL, email);
        }
        if (!passwordMatches) {
            throw loginFailed(LoginFailureReason.BAD_PASSWORD, email);
        }
        User user = users.findActiveByIdForUpdate(candidate.getId())
                .orElseThrow(() -> loginFailed(LoginFailureReason.ACCOUNT_DISABLED, email));

        LocalDateTime now = LocalDateTime.now(clock);
        refreshTokens.findOpenByUserIdForUpdate(user.getId()).ifPresent(open -> {
            SessionRevokeReason reason = open.isExpiredAt(now)
                    ? SessionRevokeReason.EXPIRED : SessionRevokeReason.REPLACED;
            open.revoke(reason, now, null);
            refreshTokens.saveAndFlush(open);
            log.info("session_closed_on_login sessionId={} userId={} reason={}", open.getId(), user.getId(), reason);
        });

        String rawToken = RefreshTokenCodec.generate();
        RefreshToken session = refreshTokens.saveAndFlush(RefreshToken.open(user, RefreshTokenCodec.hash(rawToken),
                now, properties.refreshTokenTtl(), properties.sessionMaxLifetime().forRole(user.getRole())));
        log.info("login_success userId={} role={} sessionId={}", user.getId(), user.getRole(), session.getId());
        return issue(user, session, rawToken);
    }

    /**
     * Renueva el access token y rota el refresh token (cada uno sirve una sola vez). Los cierres que descubre
     * (reutilizacion, baja, vencimiento) se confirman aunque la respuesta sea un 401 ({@code noRollbackFor}).
     *
     * @throws UnauthorizedException SESSION_EXPIRED, SESSION_REPLACED o SESSION_INVALIDATED
     */
    @Transactional(noRollbackFor = UnauthorizedException.class)
    public SessionTokens refresh(String rawRefreshToken) {
        byte[] hash = RefreshTokenCodec.hash(rawRefreshToken);
        if (hash == null) {
            log.info("refresh_rejected reason=NO_COOKIE");
            throw new UnauthorizedException(ErrorCode.SESSION_EXPIRED);
        }
        LocalDateTime now = LocalDateTime.now(clock);
        RefreshToken session = refreshTokens.findByTokenHashForUpdate(hash).orElse(null);
        if (session == null) {
            session = refreshTokens.findByPreviousTokenHashForUpdate(hash).orElse(null);
            if (session == null) {
                log.info("refresh_rejected reason=UNKNOWN_TOKEN");
                throw new UnauthorizedException(ErrorCode.SESSION_EXPIRED);
            }
            if (!session.isRevoked()) {
                session.revoke(SessionRevokeReason.REUSE_DETECTED, now, null);
                refreshTokens.saveAndFlush(session);
                log.warn("refresh_token_reuse_detected sessionId={} userId={}", session.getId(), session.getUserId());
                throw new UnauthorizedException(ErrorCode.SESSION_EXPIRED);
            }
        }
        if (session.isRevoked() || session.isDeleted()) {
            SessionVerdict verdict = session.isRevoked()
                    ? SessionAccessPolicy.verdictFor(session.getRevokeReason()) : SessionVerdict.EXPIRED;
            log.info("refresh_rejected reason={} sessionId={}", session.getRevokeReason(), session.getId());
            throw new UnauthorizedException(SessionValidationService.errorCodeOf(verdict));
        }
        User user = users.findById(session.getUserId()).orElse(null);
        if (user == null || user.isDeleted()) {
            session.revoke(SessionRevokeReason.ACCOUNT_DISABLED, now, null);
            refreshTokens.saveAndFlush(session);
            log.info("refresh_rejected reason=ACCOUNT_DISABLED sessionId={}", session.getId());
            throw new UnauthorizedException(ErrorCode.SESSION_INVALIDATED);
        }
        if (session.isExpiredAt(now)) {
            session.revoke(SessionRevokeReason.EXPIRED, now, null);
            refreshTokens.saveAndFlush(session);
            log.info("refresh_rejected reason=EXPIRED sessionId={}", session.getId());
            throw new UnauthorizedException(ErrorCode.SESSION_EXPIRED);
        }
        String rawToken = RefreshTokenCodec.generate();
        session.rotate(RefreshTokenCodec.hash(rawToken), now, properties.refreshTokenTtl());
        refreshTokens.saveAndFlush(session);
        log.info("refresh_success sessionId={} userId={} rotation={}", session.getId(), user.getId(),
                session.getRotationCount());
        return issue(user, session, rawToken);
    }

    /**
     * Cierra la sesion del refresh token presentado (LOGOUT). Idempotente: sin token, con un token desconocido o con
     * una sesion ya cerrada no hace nada ni falla.
     */
    @Transactional
    public void logout(String rawRefreshToken) {
        byte[] hash = RefreshTokenCodec.hash(rawRefreshToken);
        if (hash == null) {
            return;
        }
        refreshTokens.findByTokenHashForUpdate(hash).ifPresent(session -> {
            if (!session.isRevoked()) {
                session.revoke(SessionRevokeReason.LOGOUT, LocalDateTime.now(clock), null);
                refreshTokens.saveAndFlush(session);
                log.info("logout sessionId={} userId={}", session.getId(), session.getUserId());
            }
        });
    }

    /** Cuenta autenticada. Una cuenta dada de baja responde como sesion invalidada (RN-SH08.2). */
    @Transactional(readOnly = true)
    public UserResponse me(Long userId) {
        return users.findByIdAndDeletedAtIsNull(userId)
                .map(mapper::toResponse)
                .orElseThrow(() -> new UnauthorizedException(ErrorCode.SESSION_INVALIDATED));
    }

    private SessionTokens issue(User user, RefreshToken session, String rawToken) {
        AccessTokenIssuer.IssuedToken access = accessTokens.issue(user.getId(), user.getRole(), session.getId(),
                session.getSessionExpiresAt());
        AuthResponse response = new AuthResponse(access.value(), "Bearer",
                access.expiresAt().atZone(clock.getZone()).toOffsetDateTime(),
                toOffset(session.getSessionExpiresAt()),
                new AuthResponse.UserSummary(user.getId(), user.getFullName(), user.getRole()));
        return new SessionTokens(response, rawToken, session.getExpiresAt());
    }

    private OffsetDateTime toOffset(LocalDateTime local) {
        return local.atZone(clock.getZone()).toOffsetDateTime();
    }

    private InvalidCredentialsException loginFailed(LoginFailureReason reason, String email) {
        // El motivo real solo va al log, con el correo resumido por huella (nunca en claro).
        log.info("login_failed reason={} email={}", reason, RefreshTokenCodec.fingerprint(email));
        return new InvalidCredentialsException(reason);
    }
}
