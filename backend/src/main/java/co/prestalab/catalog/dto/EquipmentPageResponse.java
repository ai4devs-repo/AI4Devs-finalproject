package co.prestalab.catalog.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/**
 * Forma de la pagina del inventario para el contrato OpenAPI (el cuerpo real es {@code PageResponse<EquipmentResponse>},
 * con el mismo JSON). Solo documenta: ningun codigo la instancia.
 */
@Schema(description = "Página del inventario de equipos. Índice de página desde 0, tamaño máximo 50.")
public record EquipmentPageResponse(
        List<EquipmentResponse> content,
        @Schema(example = "0") int page,
        @Schema(example = "20") int size,
        @Schema(example = "42") long totalElements,
        @Schema(example = "3") int totalPages) {}
