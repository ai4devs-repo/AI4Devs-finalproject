package co.prestalab.loans.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Rechazo manual de una solicitud (HU-05a, {@code POST /api/loans/{id}/rejection}). El motivo lo ve el estudiante
 * (RN-05a.2, RN-04.7). El servicio vuelve a comprobar el largo sin los espacios de los extremos, que es como se guarda.
 */
@Schema(description = "Motivo del rechazo de una solicitud pendiente")
public record LoanRejectionRequest(
        @Schema(description = "Motivo visible para el estudiante, de 10 a 250 caracteres (sin contar los espacios de los "
                + "extremos).", example = "Equipo reservado para examen", minLength = 10, maxLength = 250,
                requiredMode = Schema.RequiredMode.REQUIRED)
        @NotNull(message = LoanRejectionRequest.REASON_MESSAGE)
        @Size(min = 10, max = 250, message = LoanRejectionRequest.REASON_MESSAGE)
        String reason) {

    public static final String REASON_MESSAGE = "El motivo debe tener entre 10 y 250 caracteres";
}
