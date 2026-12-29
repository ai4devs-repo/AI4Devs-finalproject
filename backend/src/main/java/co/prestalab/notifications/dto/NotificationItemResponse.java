package co.prestalab.notifications.dto;

import io.swagger.v3.oas.annotations.media.Schema;

/** Equipo y cantidad del préstamo al que se refiere una alerta. */
@Schema(description = "Equipo y cantidad del préstamo de una alerta")
public record NotificationItemResponse(
        @Schema(example = "Trípode Manfrotto") String name,
        @Schema(example = "2") int quantity) {}
