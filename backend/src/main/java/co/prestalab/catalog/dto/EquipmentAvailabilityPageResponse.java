package co.prestalab.catalog.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/**
 * Forma de la pagina del catalogo con disponibilidad para el contrato OpenAPI (el cuerpo real es
 * {@code PageResponse<EquipmentAvailabilityResponse>}, con el mismo JSON). Solo documenta: ningun codigo la instancia.
 */
@Schema(description = "Página del catálogo con disponibilidad. Índice de página desde 0, tamaño máximo 50.")
public record EquipmentAvailabilityPageResponse(
        List<EquipmentAvailabilityResponse> content,
        @Schema(example = "0") int page,
        @Schema(example = "12") int size,
        @Schema(example = "42") long totalElements,
        @Schema(example = "4") int totalPages) {}
