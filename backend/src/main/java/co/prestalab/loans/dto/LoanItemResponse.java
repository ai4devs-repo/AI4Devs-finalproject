package co.prestalab.loans.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/**
 * Equipo y cantidad de un prestamo, con el codigo y nombre que tiene hoy en el catalogo y, una vez devuelto, el
 * resultado de la devolucion por condicion.
 */
@Schema(description = "Equipo y cantidad de un préstamo")
public record LoanItemResponse(
        @Schema(example = "12") Long equipmentId,
        @Schema(example = "Trípode Manfrotto") String name,
        @Schema(example = "TRI-003") String inventoryCode,
        @Schema(example = "2") int quantity,
        @Schema(description = "Resultado de la devolución por condición (BUENO, CON_DESPERFECTOS, ...); vacío hasta "
                + "que el préstamo se devuelve.") List<LoanReturnLineResponse> returns) {}
