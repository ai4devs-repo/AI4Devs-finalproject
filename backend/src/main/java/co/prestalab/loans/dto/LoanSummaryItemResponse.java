package co.prestalab.loans.dto;

import io.swagger.v3.oas.annotations.media.Schema;

/** Equipo y cantidad en un listado de prestamos. */
@Schema(description = "Equipo y cantidad de un préstamo en un listado")
public record LoanSummaryItemResponse(
        @Schema(example = "12") Long equipmentId,
        @Schema(example = "Trípode Manfrotto") String name,
        @Schema(example = "2") int quantity) {}
