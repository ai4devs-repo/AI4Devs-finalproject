package co.prestalab.shared.exception;

import java.util.List;

/** HTTP 400 {@code VALIDATION_ERROR} lanzado por un servicio para un campo concreto (por ejemplo, categoryId inexistente). */
public class ValidationException extends BadRequestException {

    public ValidationException(List<FieldErrorDetail> errors) {
        super(ErrorCode.VALIDATION_ERROR);
        with("errors", List.copyOf(errors));
    }

    public ValidationException(String field, String message) {
        this(List.of(new FieldErrorDetail(field, message)));
    }
}
