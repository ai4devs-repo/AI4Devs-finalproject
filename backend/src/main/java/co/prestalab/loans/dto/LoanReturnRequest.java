package co.prestalab.loans.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import java.util.List;

/**
 * Devolucion completa de un prestamo ENTREGADO o VENCIDO ({@code POST /api/loans/{id}/return}, HU-05c). Un elemento
 * por cada equipo del prestamo; no hay devolucion parcial (RN-05c.2).
 */
@Schema(description = "Devolución de un préstamo: un elemento por cada equipo, con sus unidades por condición")
public record LoanReturnRequest(
        @Schema(description = "Un elemento por cada equipo del préstamo, sin repetir equipo.",
                requiredMode = Schema.RequiredMode.REQUIRED)
        @NotEmpty(message = "{co.prestalab.validation.Required.message}")
        List<@NotNull(message = "{co.prestalab.validation.Required.message}") @Valid LoanReturnItemRequest> items) {}
