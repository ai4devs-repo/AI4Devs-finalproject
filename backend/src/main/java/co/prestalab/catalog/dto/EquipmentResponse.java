package co.prestalab.catalog.dto;

import co.prestalab.catalog.domain.EquipmentStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.OffsetDateTime;

/** Equipo del inventario (vista de gestion de ENCARGADO y ADMIN). */
@Schema(description = "Equipo del inventario con sus unidades comprometidas y la versión para editarlo")
public record EquipmentResponse(
        @Schema(example = "7") Long id,
        @Schema(example = "LAB-001") String inventoryCode,
        @Schema(example = "Portátil Lenovo") String name,
        @Schema(example = "Portátil de 14 pulgadas con cargador", nullable = true) String description,
        @Schema(example = "2") Long categoryId,
        @Schema(example = "Cómputo") String categoryName,
        @Schema(description = "Unidades totales", example = "5", minimum = "0") int totalUnits,
        @Schema(description = "Máximo de unidades retenidas en cualquier día desde hoy (RN-02a.5).", example = "3",
                minimum = "0") int committedUnits,
        EquipmentStatus status,
        @Schema(description = "Versión para el bloqueo optimista; envíala en el PUT.", example = "0") long version,
        @Schema(example = "2026-11-10T09:05:00-05:00") OffsetDateTime createdAt) {}
