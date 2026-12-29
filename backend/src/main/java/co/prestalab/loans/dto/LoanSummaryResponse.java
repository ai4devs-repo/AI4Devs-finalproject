package co.prestalab.loans.dto;

import co.prestalab.loans.domain.LoanStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

/** Fila de "Mis préstamos": estado actual y, si fue rechazado o cancelado, el motivo visible (RN-04.7). */
@Schema(description = "Préstamo en un listado")
public record LoanSummaryResponse(
        @Schema(example = "154") Long id,
        LoanStatus status,
        @Schema(example = "2026-11-10") LocalDate startDate,
        @Schema(example = "2026-11-12") LocalDate endDate,
        @Schema(example = "Ana Pérez") String requester,
        List<LoanSummaryItemResponse> items,
        @Schema(description = "Plazo de recogida; null hasta la aprobación.", nullable = true,
                example = "2026-11-10T10:00:00-05:00") OffsetDateTime pickupDeadline,
        @Schema(description = "Motivo visible del rechazo o la cancelación; null en los demás estados.", nullable = true,
                example = "Equipo reservado para examen") String closureNote,
        @Schema(example = "2026-11-03T14:22:05-05:00") OffsetDateTime createdAt) {}
