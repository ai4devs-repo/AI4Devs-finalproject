package co.prestalab.shared.exception;

/** HTTP 403. Titularidad u origen no permitido. */
public class ForbiddenOperationException extends BusinessException {

    public ForbiddenOperationException(ErrorCode code, Object... args) {
        super(code, args);
    }
}
