package co.prestalab.loans.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

/** Un equipo y su cantidad dentro de una solicitud (RN-04.1). */
@Schema(description = "Equipo y cantidad pedidos")
public record LoanItemRequest(
        @Schema(description = "Id del equipo (GET /api/equipment).", example = "12")
        @NotNull(message = "{co.prestalab.validation.Required.message}")
        Long equipmentId,

        @Schema(description = "Unidades pedidas; al menos 1.", example = "2", minimum = "1")
        @NotNull(message = "{co.prestalab.validation.Required.message}")
        @Min(value = 1, message = "{co.prestalab.validation.MinQuantity.message}")
        Integer quantity) {}
