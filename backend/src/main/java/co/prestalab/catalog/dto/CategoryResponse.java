package co.prestalab.catalog.dto;

import io.swagger.v3.oas.annotations.media.Schema;

/** Categoria del catalogo (solo lectura: se carga por semillas). */
@Schema(description = "Categoría del catálogo")
public record CategoryResponse(
        @Schema(example = "2") Long id,
        @Schema(example = "Cómputo") String name) {}
