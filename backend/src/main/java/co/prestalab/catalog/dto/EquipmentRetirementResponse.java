package co.prestalab.catalog.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/** Resultado de la baja de un equipo (HU-02b). */
@Schema(description = "Equipo dado de baja y solicitudes rechazadas por esa baja")
public record EquipmentRetirementResponse(
        @Schema(description = "Id del equipo dado de baja", example = "7") Long id,
        @Schema(description = "Ids de las solicitudes SOLICITADO rechazadas con el motivo \"Equipo dado de baja\" "
                + "(RN-02b.3). No incluye las que se cerraron como \"Sin resolver a tiempo\".",
                example = "[41, 43]") List<Long> rejectedLoanIds) {}
