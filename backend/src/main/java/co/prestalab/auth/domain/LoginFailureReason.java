package co.prestalab.auth.domain;

/** Motivo interno de un inicio de sesion fallido: solo va al log, nunca al cliente (RN-01b.2). */
public enum LoginFailureReason {
    UNKNOWN_EMAIL,
    BAD_PASSWORD,
    ACCOUNT_DISABLED
}
