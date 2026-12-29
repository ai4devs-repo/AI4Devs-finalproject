package co.prestalab.shared.exception;

/** HTTP 409. Regla de negocio o de estado. */
public class ConflictException extends BusinessException {

    public ConflictException(ErrorCode code, Object... args) {
        super(code, args);
    }
}
