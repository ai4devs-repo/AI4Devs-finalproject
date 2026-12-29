package co.prestalab.loans.dto;

import co.prestalab.loans.domain.ReturnCondition;
import io.swagger.v3.oas.annotations.media.Schema;

/** Resultado de la devolucion de un item en una condicion (vacio en el detalle hasta que se devuelve). */
@Schema(description = "Unidades de un equipo devueltas en una condición")
public record LoanReturnLineResponse(
        @Schema(example = "CON_DESPERFECTOS") ReturnCondition condition,
        @Schema(example = "1") int quantity,
        @Schema(description = "Observación; null si no se escribió (solo posible en BUENO).", nullable = true,
                example = "Rayón en la carcasa") String notes) {}
