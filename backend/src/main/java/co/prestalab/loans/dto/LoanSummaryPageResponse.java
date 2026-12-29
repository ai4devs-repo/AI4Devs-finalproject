package co.prestalab.loans.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/**
 * Forma de la pagina de prestamos para el contrato OpenAPI (el cuerpo real es
 * {@code PageResponse<LoanSummaryResponse>}, con el mismo JSON). Solo documenta: ningun codigo la instancia.
 */
@Schema(description = "Página de préstamos. Índice de página desde 0, tamaño máximo 50.")
public record LoanSummaryPageResponse(
        List<LoanSummaryResponse> content,
        @Schema(example = "0") int page,
        @Schema(example = "20") int size,
        @Schema(example = "42") long totalElements,
        @Schema(example = "3") int totalPages) {}
