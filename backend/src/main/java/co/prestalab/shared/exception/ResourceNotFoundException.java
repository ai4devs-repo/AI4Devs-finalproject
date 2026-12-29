package co.prestalab.shared.exception;

/** HTTP 404. Recurso inexistente (o que no se debe revelar). */
public class ResourceNotFoundException extends BusinessException {

    public ResourceNotFoundException(ErrorCode code, Object... args) {
        super(code, args);
    }
}
