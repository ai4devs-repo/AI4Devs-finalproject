package co.prestalab.loans.dto;

import co.prestalab.loans.domain.LoanStatus;
import io.swagger.v3.oas.annotations.media.Schema;

/** Filtros de "Mis préstamos" (GET /api/loans/mine). Un {@code status} que no sea un estado conocido responde 400. */
@Schema(description = "Filtros de la lista de mis préstamos")
public record MyLoansSearchRequest(
        @Schema(description = "Solo los préstamos en ese estado (estado guardado).", example = "SOLICITADO",
                nullable = true) LoanStatus status) {}
