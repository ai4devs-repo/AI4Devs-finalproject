package co.prestalab.loans.dto;

import co.prestalab.loans.domain.ClosureReason;
import co.prestalab.loans.domain.LoanStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * Detalle de un prestamo (POST /api/loans y GET /api/loans/{id}). Los hitos que aun no ocurren valen {@code null}.
 * Los instantes llevan el desplazamiento de America/Bogota y las fechas de negocio son {@code YYYY-MM-DD}.
 */
@Schema(description = "Detalle de un préstamo con sus ítems, hitos e historial de estados")
public record LoanResponse(
        @Schema(example = "154") Long id,
        LoanStatus status,
        @Schema(example = "2026-11-10") LocalDate startDate,
        @Schema(example = "2026-11-12") LocalDate endDate,
        @Schema(description = "Fecha fin efectiva (el posterior entre `endDate` y el día de la entrega); null hasta la entrega.",
                nullable = true, example = "2026-11-12") LocalDate effectiveEndDate,
        @Schema(description = "Nombre del estudiante titular.", example = "Ana Pérez") String requester,
        List<LoanItemResponse> items,
        @Schema(description = "Plazo de recogida; null hasta la aprobación.", nullable = true) OffsetDateTime pickupDeadline,
        @Schema(nullable = true) OffsetDateTime approvedAt,
        @Schema(nullable = true) OffsetDateTime deliveredAt,
        @Schema(nullable = true) OffsetDateTime returnedAt,
        @Schema(description = "Instante del rechazo o la cancelación.", nullable = true) OffsetDateTime closedAt,
        @Schema(nullable = true) ClosureReason closureReason,
        @Schema(description = "Motivo visible: el texto del rechazo o la cancelación, o el texto fijo (\"No recogido\", "
                + "\"Sin resolver a tiempo\", \"Equipo dado de baja\", \"Cancelado por usuario\").", nullable = true,
                example = "Equipo reservado para examen") String closureNote,
        List<LoanStatusHistoryResponse> statusHistory,
        @Schema(example = "2026-11-03T14:22:05-05:00") OffsetDateTime createdAt) {}
