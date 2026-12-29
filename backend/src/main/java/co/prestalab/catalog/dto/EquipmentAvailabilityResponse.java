package co.prestalab.catalog.dto;

import co.prestalab.catalog.domain.EquipmentStatus;
import io.swagger.v3.oas.annotations.media.Schema;

/** Equipo del catalogo con sus unidades disponibles en el rango consultado (HU-03); visible para los tres roles. */
@Schema(description = "Equipo del catálogo con las unidades disponibles en el rango consultado")
public record EquipmentAvailabilityResponse(
        @Schema(example = "7") Long id,
        @Schema(example = "CAM-001") String inventoryCode,
        @Schema(example = "Cámara Canon EOS R10") String name,
        @Schema(example = "Cámara mirrorless con lente 18-45 mm", nullable = true) String description,
        @Schema(example = "2") Long categoryId,
        @Schema(example = "Audiovisual") String categoryName,
        @Schema(description = "Unidades totales del equipo. Con 0 (todas dañadas o perdidas, RN-05d.3) la interfaz "
                + "muestra \"No disponible\" y no \"Agotado en estas fechas\".", example = "5", minimum = "0")
        int totalUnits,
        @Schema(description = "DISPONIBLE, o MANTENIMIENTO (la interfaz lo muestra como \"No disponible\").")
        EquipmentStatus status,
        @Schema(description = "Unidades totales menos las retenidas en el rango por préstamos APROBADO, ENTREGADO o "
                + "VENCIDO (RN-03.2); nunca negativa. Un equipo en MANTENIMIENTO siempre informa 0.", example = "2",
                minimum = "0") int availableUnits) {}
