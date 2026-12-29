package co.prestalab.shared.exception;

/** HTTP 401. Sin autenticacion valida. */
public class UnauthorizedException extends BusinessException {

    public UnauthorizedException(ErrorCode code, Object... args) {
        super(code, args);
    }
}
