package co.prestalab.catalog.controller;

import co.prestalab.catalog.dto.CategoryResponse;
import co.prestalab.catalog.mapper.CategoryMapper;
import co.prestalab.catalog.service.CategoryService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.Duration;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Categorias del catalogo. Solo lectura: se cargan por semillas, no hay endpoint de gestion (S-3). */
@RestController
@RequestMapping("/api/categories")
@RequiredArgsConstructor
@Tag(name = "Catálogo", description = "Categorías y equipos.")
public class CategoryController {

    static final Duration CLIENT_CACHE = Duration.ofMinutes(5);

    private final CategoryService categoryService;
    private final CategoryMapper mapper;

    @GetMapping
    @PreAuthorize("isAuthenticated()")
    @Operation(operationId = "listCategories", summary = "Lista las categorías (cacheada)",
            description = "Cualquier rol con sesión vigente. Sin paginar: lista pequeña, ordenada por nombre y cargada "
                    + "solo por semillas. Responde `Cache-Control: private, max-age=300`.")
    @ApiResponse(responseCode = "200", description = "Categorías activas por nombre",
            headers = @Header(name = "Cache-Control", description = "private, max-age=300",
                    schema = @Schema(type = "string")),
            content = @Content(mediaType = "application/json",
                    array = @ArraySchema(schema = @Schema(implementation = CategoryResponse.class))))
    public ResponseEntity<List<CategoryResponse>> list() {
        List<CategoryResponse> body = categoryService.findAll().stream().map(mapper::toResponse).toList();
        return ResponseEntity.ok().cacheControl(CacheControl.maxAge(CLIENT_CACHE).cachePrivate()).body(body);
    }
}
