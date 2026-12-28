package co.prestalab.auth.domain;

import java.time.LocalDateTime;

/**
 * Regla pura de la comprobacion por peticion (ADR 2.6.3) y de la renovacion. El orden de las condiciones es el del
 * ADR: baja o cierre administrativo, desplazamiento, cierre o vencimiento.
 */
public final class SessionAccessPolicy {

    private SessionAccessPolicy() {}

    /**
     * Veredicto de una sesion existente para una peticion autenticada. {@code expires_at} (inactividad del refresh) no
     * se usa: el access token siempre vence antes (15 < 30 min).
     */
    public static SessionVerdict evaluate(LocalDateTime revokedAt, SessionRevokeReason revokeReason,
            LocalDateTime sessionExpiresAt, boolean sessionDeleted, boolean userDeleted, LocalDateTime now) {
        if (userDeleted) {
            return SessionVerdict.INVALIDATED;
        }
        if (revokedAt != null) {
            return verdictFor(revokeReason);
        }
        if (sessionDeleted || !now.isBefore(sessionExpiresAt)) {
            return SessionVerdict.EXPIRED;
        }
        return SessionVerdict.ACTIVE;
    }

    /** Veredicto de una sesion revocada segun el motivo interno (que nunca llega al cliente). */
    public static SessionVerdict verdictFor(SessionRevokeReason reason) {
        if (reason == null) {
            return SessionVerdict.EXPIRED;
        }
        return switch (reason) {
            case ACCOUNT_DISABLED, CLOSED_BY_ADMIN -> SessionVerdict.INVALIDATED;
            case REPLACED -> SessionVerdict.REPLACED;
            case LOGOUT, EXPIRED, REUSE_DETECTED -> SessionVerdict.EXPIRED;
        };
    }
}
