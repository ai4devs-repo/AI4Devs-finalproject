package co.prestalab.loans.dto;

import io.swagger.v3.oas.annotations.media.Schema;

/** Equipo y cantidad de un prestamo, con el codigo y nombre que tiene hoy en el catalogo. */
@Schema(description = "Equipo y cantidad de un préstamo")
public record LoanItemResponse(
        @Schema(example = "12") Long equipmentId,
        @Schema(example = "Trípode Manfrotto") String name,
        @Schema(example = "TRI-003") String inventoryCode,
        @Schema(example = "2") int quantity) {}
