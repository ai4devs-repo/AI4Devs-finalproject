package co.prestalab.catalog.dto;

import co.prestalab.shared.validation.ValidDateRange;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;

/**
 * Filtros de la busqueda con disponibilidad ({@code GET /api/equipment}, HU-03). El rango cumple las convenciones
 * comunes (RN-03.5): fin no anterior a inicio (error en {@code to}), maximo 7 dias contando ambos extremos (error en
 * {@code to}) e inicio no anterior a hoy (error en {@code from}); si no se cumple, no se ejecuta la busqueda.
 */
@ValidDateRange(startField = "from", endField = "to")
@Schema(description = "Filtros de la búsqueda de equipos con disponibilidad en un rango de fechas")
public record EquipmentAvailabilityRequest(
        @Schema(description = "Texto en el nombre (coincidencia parcial, sin distinguir mayúsculas ni tildes).",
                maxLength = 120, example = "cámara")
        @Size(max = 120, message = "{co.prestalab.validation.MaxLength.message}")
        String q,

        @Schema(description = "Categoría exacta", example = "2")
        Long categoryId,

        @Schema(description = "Inicio del rango (incluido). No anterior a hoy.", example = "2026-11-11",
                requiredMode = Schema.RequiredMode.REQUIRED)
        @NotNull(message = "{co.prestalab.validation.Required.message}")
        LocalDate from,

        @Schema(description = "Fin del rango (incluido). Rango de máximo 7 días contando ambos extremos: fin hasta 6 "
                + "días después del inicio.", example = "2026-11-13", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotNull(message = "{co.prestalab.validation.Required.message}")
        LocalDate to) {}
