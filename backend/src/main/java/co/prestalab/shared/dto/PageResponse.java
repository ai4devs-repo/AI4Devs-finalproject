package co.prestalab.shared.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import java.util.function.Function;
import org.springframework.data.domain.Page;

/** Pagina de resultados con JSON estable (nunca se serializa {@code Page} de Spring). Indice de pagina desde 0. */
@Schema(description = "Respuesta paginada. Indice de pagina desde 0, tamano maximo 50.")
public record PageResponse<T>(
        @Schema(description = "Elementos de la pagina") List<T> content,
        @Schema(description = "Indice de la pagina, desde 0", example = "0") int page,
        @Schema(description = "Tamano de la pagina", example = "20") int size,
        @Schema(description = "Total de elementos", example = "42") long totalElements,
        @Schema(description = "Total de paginas", example = "3") int totalPages) {

    public static <T> PageResponse<T> from(Page<T> page) {
        return new PageResponse<>(page.getContent(), page.getNumber(), page.getSize(), page.getTotalElements(),
                page.getTotalPages());
    }

    public static <S, T> PageResponse<T> from(Page<S> page, Function<? super S, ? extends T> mapper) {
        return new PageResponse<>(page.getContent().stream().<T>map(mapper).toList(), page.getNumber(),
                page.getSize(), page.getTotalElements(), page.getTotalPages());
    }
}
