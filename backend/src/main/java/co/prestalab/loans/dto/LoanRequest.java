package co.prestalab.loans.dto;

import co.prestalab.shared.validation.ValidDateRange;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;
import java.util.List;

/**
 * Solicitud de prestamo (HU-04, {@code POST /api/loans}). El rango cumple las convenciones comunes (RN-04.2): fin no
 * anterior a inicio y maximo 7 dias contando ambos extremos (error en {@code endDate}) e inicio no anterior a hoy
 * (error en {@code startDate}, se permite hoy). El titular es siempre quien envia la peticion: no se manda en el cuerpo.
 * Que los equipos no se repitan lo comprueba el servicio antes de bloquear nada.
 */
@ValidDateRange(startField = "startDate", endField = "endDate")
@Schema(description = "Solicitud de préstamo de uno o más equipos para un rango de hasta 7 días")
public record LoanRequest(
        @Schema(description = "Inicio del préstamo (incluido). No anterior a hoy; se permite hoy.",
                example = "2026-11-10", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotNull(message = "{co.prestalab.validation.Required.message}")
        LocalDate startDate,

        @Schema(description = "Fin del préstamo (incluido). No anterior a `startDate` y como máximo 6 días después "
                + "(rango de 7 días contando ambos extremos).", example = "2026-11-12",
                requiredMode = Schema.RequiredMode.REQUIRED)
        @NotNull(message = "{co.prestalab.validation.Required.message}")
        LocalDate endDate,

        @Schema(description = "Equipos pedidos, sin repetir; al menos uno.", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotEmpty(message = "{co.prestalab.validation.Required.message}")
        List<@NotNull(message = "{co.prestalab.validation.Required.message}") @Valid LoanItemRequest> items) {}
