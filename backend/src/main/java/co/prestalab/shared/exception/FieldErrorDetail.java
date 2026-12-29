package co.prestalab.shared.exception;

/** Elemento de {@code errors[]} de un {@code VALIDATION_ERROR}: ruta del campo y mensaje exacto de la historia. */
public record FieldErrorDetail(String field, String message) {}
