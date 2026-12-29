package co.prestalab.loans.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import java.util.List;

/** Devolucion de un equipo del prestamo: sus unidades repartidas por condicion. */
@Schema(description = "Devolución de un equipo del préstamo")
public record LoanReturnItemRequest(
        @Schema(description = "Id del equipo, uno de los del préstamo.", example = "12",
                requiredMode = Schema.RequiredMode.REQUIRED)
        @NotNull(message = "{co.prestalab.validation.Required.message}")
        Long equipmentId,

        @Schema(description = "Líneas por condición, sin repetir condición. La suma de `quantity` debe igualar las "
                + "unidades prestadas del equipo.", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotEmpty(message = "{co.prestalab.validation.Required.message}")
        List<@NotNull(message = "{co.prestalab.validation.Required.message}") @Valid LoanReturnLineRequest> lines) {}
