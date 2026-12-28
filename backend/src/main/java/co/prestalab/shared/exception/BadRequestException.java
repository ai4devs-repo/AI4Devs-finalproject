package co.prestalab.shared.exception;

/** HTTP 400. Consistencia con el recurso o dato de entrada invalido que solo el servicio puede detectar. */
public class BadRequestException extends BusinessException {

    public BadRequestException(ErrorCode code, Object... args) {
        super(code, args);
    }
}
