package co.prestalab.catalog.dto;

import co.prestalab.catalog.domain.EquipmentStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

/**
 * Alta y edicion de un equipo (HU-02a). Toda la validacion de forma vive aqui, con los textos de las historias, para
 * que ningun valor invalido llegue a la entidad. {@code version} solo se exige en la edicion (lo comprueba el servicio).
 */
@Schema(description = "Datos de un equipo. En la edición (PUT) `version` es obligatoria.")
public record EquipmentRequest(
        @Schema(description = "Código de inventario, único en todo el catálogo (incluye equipos dados de baja).",
                example = "LAB-001", minLength = 1, maxLength = 30)
        @NotBlank(message = "{co.prestalab.validation.Required.message}")
        @Size(max = 30, message = "{co.prestalab.validation.MaxLength.message}")
        String inventoryCode,

        @Schema(example = "Portátil Lenovo", minLength = 1, maxLength = 120)
        @NotBlank(message = "{co.prestalab.validation.Required.message}")
        @Size(max = 120, message = "{co.prestalab.validation.MaxLength.message}")
        String name,

        @Schema(example = "Portátil de 14 pulgadas con cargador", maxLength = 500, nullable = true)
        @Size(max = 500, message = "{co.prestalab.validation.MaxLength.message}")
        String description,

        @Schema(description = "Id de una categoría existente (GET /api/categories).", example = "2")
        @NotNull(message = "{co.prestalab.validation.Required.message}")
        Long categoryId,

        @Schema(description = "Unidades totales; al menos 1.", example = "5", minimum = "1")
        @NotNull(message = "{co.prestalab.validation.Required.message}")
        @Min(value = 1, message = "{co.prestalab.validation.MinUnits.message}")
        Integer totalUnits,

        @Schema(description = "MANTENIMIENTO se muestra como \"No disponible\" y no admite nuevas solicitudes.",
                example = "DISPONIBLE")
        @NotNull(message = "{co.prestalab.validation.Required.message}")
        EquipmentStatus status,

        @Schema(description = "Versión del equipo que leíste (bloqueo optimista). Obligatoria en PUT; se ignora en POST.",
                example = "0", nullable = true)
        @PositiveOrZero(message = "La versión no es válida")
        Long version) {}
