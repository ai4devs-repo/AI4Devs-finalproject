package co.prestalab.catalog.dto;

import co.prestalab.catalog.domain.EquipmentStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Size;

/** Filtros del inventario ({@code GET /api/equipment/inventory}); todos opcionales. */
public record EquipmentSearchRequest(
        @Schema(description = "Texto en el nombre (coincidencia parcial, sin distinguir mayúsculas ni tildes).",
                maxLength = 120, example = "portátil")
        @Size(max = 120, message = "{co.prestalab.validation.MaxLength.message}")
        String q,

        @Schema(description = "Categoría exacta", example = "2")
        Long categoryId,

        @Schema(description = "Estado del equipo") EquipmentStatus status) {}
