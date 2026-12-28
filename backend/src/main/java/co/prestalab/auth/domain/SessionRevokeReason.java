package co.prestalab.auth.domain;

/**
 * Motivo interno del cierre de una sesion ({@code refresh_tokens.revoke_reason}, ADR 0001 2.6.2 a 2.6.4). Nunca
 * llega al cliente: el {@code code} visible se deriva de el (SESSION_EXPIRED, SESSION_REPLACED o
 * SESSION_INVALIDATED) y el motivo real solo va al log.
 */
public enum SessionRevokeReason {
    /** Cierre de sesion del propio usuario (RN-SH09.5). */
    LOGOUT,
    /** Se presento un refresh token ya rotado: posible robo. */
    REUSE_DETECTED,
    /** Baja de la cuenta (SH-08); {@code revoked_by} es el ADMIN, o NULL si la detecto la renovacion. */
    ACCOUNT_DISABLED,
    /** Desplazada por un nuevo inicio de sesion (SH-10; antes de SH-10, sin preguntar: A-4). */
    REPLACED,
    /** Vencida (inactividad o vida maxima) y cerrada al iniciar otra o al intentar renovarla. */
    EXPIRED,
    /** Cerrada por un ADMIN (SH-12); {@code revoked_by} obligatorio. */
    CLOSED_BY_ADMIN;

    /** Los unicos motivos que registran al ADMIN que cerro la sesion ({@code chk_refresh_tokens_revocation}). */
    public boolean allowsRevokedBy() {
        return this == CLOSED_BY_ADMIN || this == ACCOUNT_DISABLED;
    }

    public boolean requiresRevokedBy() {
        return this == CLOSED_BY_ADMIN;
    }
}
