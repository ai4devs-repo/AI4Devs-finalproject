package co.prestalab.auth.domain;

/** Resultado de comprobar una sesion: {@code ACTIVE} o el motivo (agrupado) por el que ya no sirve. */
public enum SessionVerdict {
    ACTIVE,
    /** Cerrada por el usuario, vencida, reutilizada o inexistente: SESSION_EXPIRED. */
    EXPIRED,
    /** Desplazada por otro inicio de sesion: SESSION_REPLACED. */
    REPLACED,
    /** Cuenta dada de baja o sesion cerrada por un ADMIN: SESSION_INVALIDATED. */
    INVALIDATED
}
