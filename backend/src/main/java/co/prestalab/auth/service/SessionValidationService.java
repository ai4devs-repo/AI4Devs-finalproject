package co.prestalab.auth.service;

import co.prestalab.auth.domain.SessionAccessPolicy;
import co.prestalab.auth.domain.SessionVerdict;
import co.prestalab.auth.repository.RefreshTokenRepository;
import co.prestalab.auth.repository.RefreshTokenRepository.SessionStatusView;
import co.prestalab.shared.exception.ErrorCode;
import co.prestalab.shared.exception.UnauthorizedException;
import java.time.Clock;
import java.time.LocalDateTime;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Comprobacion de cuenta y sesion de toda peticion autenticada (ADR 2.6.3, D-20). Una sola lectura por llave primaria,
 * sin cache y fuera de transaccion; si la lectura falla la excepcion se propaga y la peticion no continua (falla
 * cerrada, 500).
 */
@Service
@RequiredArgsConstructor
public class SessionValidationService {

    private static final Logger log = LoggerFactory.getLogger(SessionValidationService.class);

    private final RefreshTokenRepository refreshTokens;
    private final Clock clock;

    /**
     * @throws UnauthorizedException {@code SESSION_INVALIDATED} (baja o cierre administrativo), {@code SESSION_REPLACED}
     *     (desplazada) o {@code SESSION_EXPIRED} (cerrada por el usuario, vencida o inexistente)
     */
    public void requireActiveSession(Long sessionId, Long userId) {
        SessionVerdict verdict = refreshTokens.findSessionStatus(sessionId, userId)
                .map(this::verdictOf)
                .orElse(SessionVerdict.EXPIRED);
        if (verdict != SessionVerdict.ACTIVE) {
            // El motivo interno (revoke_reason) vive en la base; al cliente solo llega el codigo agrupado.
            log.info("session_rejected sessionId={} userId={} verdict={}", sessionId, userId, verdict);
            throw new UnauthorizedException(errorCodeOf(verdict));
        }
    }

    public static ErrorCode errorCodeOf(SessionVerdict verdict) {
        return switch (verdict) {
            case INVALIDATED -> ErrorCode.SESSION_INVALIDATED;
            case REPLACED -> ErrorCode.SESSION_REPLACED;
            case EXPIRED, ACTIVE -> ErrorCode.SESSION_EXPIRED;
        };
    }

    private SessionVerdict verdictOf(SessionStatusView status) {
        return SessionAccessPolicy.evaluate(status.getRevokedAt(), status.getRevokeReason(),
                status.getSessionExpiresAt(), status.getSessionDeletedAt() != null,
                status.getUserDeletedAt() != null, LocalDateTime.now(clock));
    }
}
