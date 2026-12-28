package co.prestalab.loans.dto;

import co.prestalab.loans.domain.LoanStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDate;
import org.springframework.format.annotation.DateTimeFormat;

/**
 * Filtros de la bandeja del ENCARGADO o ADMIN ({@code GET /api/loans}). Sin {@code status} se listan las SOLICITADO. El
 * rango compara contra la fecha de inicio, extremos incluidos. Un {@code status} desconocido o una fecha mal formada
 * responde 400.
 */
@Schema(description = "Filtros de la bandeja de préstamos")
public record LoansInboxSearchRequest(
        @Schema(description = "Estado a listar; por defecto SOLICITADO.", example = "SOLICITADO", nullable = true)
        LoanStatus status,
        @Schema(description = "Fecha de inicio mínima (incluida).", example = "2026-11-10", nullable = true)
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
        @Schema(description = "Fecha de inicio máxima (incluida).", example = "2026-11-17", nullable = true)
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {}
