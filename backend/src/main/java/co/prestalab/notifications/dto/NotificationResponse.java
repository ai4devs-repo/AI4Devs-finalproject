package co.prestalab.notifications.dto;

import co.prestalab.notifications.domain.NotificationType;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

/** Alerta de la bandeja. Los datos del préstamo se leen de {@code loans}; no se copian. */
@Schema(description = "Alerta dentro de la aplicación")
public record NotificationResponse(
        @Schema(example = "31") Long id,
        @Schema(description = "Tipo de alerta. Hoy solo se emiten NO_RECOGIDO y SIN_RESOLVER_A_TIEMPO",
                example = "NO_RECOGIDO") NotificationType type,
        @Schema(description = "Préstamo al que se refiere", example = "154") Long loanId,
        @Schema(description = "Nombre del titular del préstamo", example = "Ana Pérez") String requester,
        @Schema(description = "Equipos y cantidades") List<NotificationItemResponse> items,
        @Schema(example = "2031-06-10") LocalDate startDate,
        @Schema(description = "Fecha fin; la efectiva si ya existe", example = "2031-06-11") LocalDate endDate,
        @Schema(description = "Motivo visible del cierre", example = "No recogido") String reason,
        @Schema(description = "Cuándo se leyó; null si no se ha leído", nullable = true,
                example = "2031-06-10T12:30:00-05:00") OffsetDateTime readAt,
        @Schema(example = "2031-06-10T12:00:00-05:00") OffsetDateTime createdAt) {}
