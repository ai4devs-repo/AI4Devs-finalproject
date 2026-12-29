package co.prestalab.notifications.dto;

import io.swagger.v3.oas.annotations.media.Schema;

/** Contador de alertas sin leer de la persona autenticada. */
@Schema(description = "Cantidad de alertas sin leer")
public record UnreadCountResponse(@Schema(example = "3") long count) {}
