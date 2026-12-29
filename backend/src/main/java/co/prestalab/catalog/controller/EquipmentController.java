package co.prestalab.catalog.controller;

import co.prestalab.catalog.dto.EquipmentAvailabilityPageResponse;
import co.prestalab.catalog.dto.EquipmentAvailabilityRequest;
import co.prestalab.catalog.dto.EquipmentAvailabilityResponse;
import co.prestalab.catalog.dto.EquipmentPageResponse;
import co.prestalab.catalog.dto.EquipmentRequest;
import co.prestalab.catalog.dto.EquipmentResponse;
import co.prestalab.catalog.dto.EquipmentRetirementResponse;
import co.prestalab.catalog.dto.EquipmentSearchRequest;
import co.prestalab.catalog.service.EquipmentService;
import co.prestalab.shared.dto.PageResponse;
import co.prestalab.shared.security.AuthenticatedUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.net.URI;
import lombok.RequiredArgsConstructor;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Catalogo de equipos. La busqueda con disponibilidad ({@code GET /api/equipment}, HU-03) la usan los tres roles; la
 * gestion (HU-02a) es solo de ENCARGADO y ADMIN. La baja ({@code DELETE}, HU-02b) tambien.
 */
@RestController
@RequestMapping("/api/equipment")
@RequiredArgsConstructor
@Tag(name = "Catálogo", description = "Categorías y equipos.")
public class EquipmentController {

    private static final String PROBLEM_JSON = "application/problem+json";
    private static final String PROBLEM_REF = "#/components/schemas/ProblemDetail";
    private static final String MANAGER = "hasAnyRole('ENCARGADO', 'ADMIN')";

    private final EquipmentService equipmentService;

    @GetMapping
    @PreAuthorize("isAuthenticated()")
    @Operation(operationId = "searchEquipment", summary = "Busca equipos y calcula su disponibilidad en un rango",
            description = "Disponible para ESTUDIANTE, ENCARGADO y ADMIN (HU-03). Los equipos dados de baja no aparecen; "
                    + "los equipos en MANTENIMIENTO aparecen con `status` MANTENIMIENTO (la interfaz los muestra como "
                    + "\"No disponible\") y 0 unidades disponibles. `availableUnits` = unidades totales menos las "
                    + "retenidas en el rango por préstamos APROBADO (hasta su plazo de recogida o su fecha fin, el "
                    + "posterior), ENTREGADO o VENCIDO (hasta devolverse); las solicitudes SOLICITADO no retienen. "
                    + "Nunca negativa. `q` busca por coincidencia parcial en el nombre, sin distinguir mayúsculas ni "
                    + "tildes. El rango (`from`, `to`) es obligatorio, de máximo 7 días contando ambos extremos, y el "
                    + "inicio no puede ser anterior a hoy. Orden permitido en `sort`: `name` (por defecto). Tamaño "
                    + "por defecto 12, máximo 50.")
    @ApiResponse(responseCode = "200", description = "Página de equipos con sus unidades disponibles",
            content = @Content(mediaType = "application/json",
                    schema = @Schema(implementation = EquipmentAvailabilityPageResponse.class)))
    @ApiResponse(responseCode = "400", description = "VALIDATION_ERROR con errors[] {field, message}: \"La fecha fin no "
            + "puede ser anterior a la fecha inicio\" y \"El rango máximo es de 7 días\" (campo `to`), \"La fecha de "
            + "inicio no puede ser anterior a hoy\" (campo `from`), \"Este campo es obligatorio\" (`from` o `to` "
            + "ausentes), \"El valor no es válido\" (fecha o `categoryId` con formato inválido) y orden no permitido. "
            + "No se ejecuta la búsqueda.",
            content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(ref = PROBLEM_REF)))
    public PageResponse<EquipmentAvailabilityResponse> search(@Valid @ParameterObject EquipmentAvailabilityRequest filter,
            @ParameterObject @PageableDefault(size = 12) Pageable pageable) {
        return equipmentService.searchAvailability(filter, pageable);
    }

    @PostMapping
    @PreAuthorize(MANAGER)
    @Operation(operationId = "createEquipment", summary = "Crea un equipo (ENCARGADO o ADMIN)",
            description = "Todo equipo tiene código de inventario único (también frente a equipos dados de baja), "
                    + "nombre, categoría existente, al menos 1 unidad y estado. `version` se ignora.")
    @ApiResponse(responseCode = "201", description = "Equipo creado",
            headers = @Header(name = "Location", description = "URL del equipo creado",
                    schema = @Schema(type = "string", example = "/api/equipment/7")),
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = EquipmentResponse.class)))
    @ApiResponse(responseCode = "400", description = "VALIDATION_ERROR con errors[] {field, message}: \"Las unidades "
            + "deben ser al menos 1\", \"Este campo es obligatorio\", \"No puede superar {max} caracteres\" y "
            + "\"La categoría no existe\" (campo categoryId). MALFORMED_REQUEST si el cuerpo no es JSON válido.",
            content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(ref = PROBLEM_REF)))
    @ApiResponse(responseCode = "409", description = "INVENTORY_CODE_EXISTS \"El código de inventario ya existe\" "
            + "(incluye equipos dados de baja y altas simultáneas).",
            content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(ref = PROBLEM_REF)))
    public ResponseEntity<EquipmentResponse> create(@Valid @RequestBody EquipmentRequest request) {
        EquipmentResponse created = equipmentService.create(request);
        return ResponseEntity.created(URI.create("/api/equipment/" + created.id())).body(created);
    }

    @GetMapping("/inventory")
    @PreAuthorize(MANAGER)
    @Operation(operationId = "listInventory", summary = "Lista el inventario (ENCARGADO o ADMIN)",
            description = "Equipos activos, ordenados por nombre y luego por id. Orden permitido en `sort`: `name` (por "
                    + "defecto) e `inventoryCode`; otro valor responde 400. Tamaño por defecto 20, máximo 50. "
                    + "`q` busca por coincidencia parcial en el nombre, sin distinguir mayúsculas ni tildes.")
    @ApiResponse(responseCode = "200", description = "Página de equipos con sus unidades comprometidas",
            content = @Content(mediaType = "application/json",
                    schema = @Schema(implementation = EquipmentPageResponse.class)))
    @ApiResponse(responseCode = "400", description = "VALIDATION_ERROR (orden o filtro inválidos) o MALFORMED_REQUEST "
            + "(valor de `status` o `categoryId` no reconocido).",
            content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(ref = PROBLEM_REF)))
    public PageResponse<EquipmentResponse> inventory(@Valid @ParameterObject EquipmentSearchRequest filter,
            @ParameterObject @PageableDefault(size = 20) Pageable pageable) {
        return equipmentService.findInventory(filter, pageable);
    }

    @GetMapping("/{id}")
    @PreAuthorize(MANAGER)
    @Operation(operationId = "getEquipment", summary = "Detalle de un equipo (ENCARGADO o ADMIN)",
            description = "Incluye las unidades comprometidas y `version` para la edición con bloqueo optimista.")
    @ApiResponse(responseCode = "200", description = "Equipo",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = EquipmentResponse.class)))
    @ApiResponse(responseCode = "404", description = "EQUIPMENT_NOT_FOUND \"Equipo no encontrado\" (no existe o está "
            + "dado de baja).",
            content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(ref = PROBLEM_REF)))
    public EquipmentResponse get(@PathVariable Long id) {
        return equipmentService.findById(id);
    }

    @PutMapping("/{id}")
    @PreAuthorize(MANAGER)
    @Operation(operationId = "updateEquipment", summary = "Edita un equipo (ENCARGADO o ADMIN)",
            description = "Reemplaza los datos del equipo. `version` es obligatoria y debe ser la que devolvió la última "
                    + "lectura. Las unidades totales no pueden reducirse por debajo de las comprometidas.")
    @ApiResponse(responseCode = "200", description = "Equipo actualizado (con la nueva `version`)",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = EquipmentResponse.class)))
    @ApiResponse(responseCode = "400", description = "VALIDATION_ERROR con errors[] {field, message} (mismos textos que "
            + "el alta; `version` ausente: \"Este campo es obligatorio\").",
            content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(ref = PROBLEM_REF)))
    @ApiResponse(responseCode = "404", description = "EQUIPMENT_NOT_FOUND \"Equipo no encontrado\".",
            content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(ref = PROBLEM_REF)))
    @ApiResponse(responseCode = "409", description = "COMMITTED_UNITS \"Hay {n} unidades comprometidas\"; "
            + "INVENTORY_CODE_EXISTS \"El código de inventario ya existe\"; CONCURRENT_MODIFICATION \"Otra operación "
            + "modificó este registro. Actualiza e intenta de nuevo\" (versión desactualizada).",
            content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(ref = PROBLEM_REF)))
    public EquipmentResponse update(@PathVariable Long id, @Valid @RequestBody EquipmentRequest request) {
        return equipmentService.update(id, request);
    }

    @DeleteMapping("/{id}")
    @PreAuthorize(MANAGER)
    @Operation(operationId = "retireEquipment", summary = "Da de baja un equipo (ENCARGADO o ADMIN)",
            description = "Baja lógica (HU-02b): el equipo deja de aparecer en el catálogo y el inventario, y su "
                    + "historial de préstamos se conserva. Las solicitudes SOLICITADO que lo incluyen se rechazan "
                    + "completas con el motivo \"Equipo dado de baja\" (las de inicio ya pasado se cierran como "
                    + "\"Sin resolver a tiempo\" y no figuran en `rejectedLoanIds`). Se rechaza si tiene préstamos "
                    + "APROBADO con plazo de recogida vigente, ENTREGADO o VENCIDO.")
    @ApiResponse(responseCode = "200", description = "Equipo dado de baja y solicitudes rechazadas",
            content = @Content(mediaType = "application/json",
                    schema = @Schema(implementation = EquipmentRetirementResponse.class)))
    @ApiResponse(responseCode = "403", description = "ACCESS_DENIED \"Acceso denegado\" (rol ESTUDIANTE).",
            content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(ref = PROBLEM_REF)))
    @ApiResponse(responseCode = "404", description = "EQUIPMENT_NOT_FOUND \"Equipo no encontrado\" (no existe o ya "
            + "está dado de baja).",
            content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(ref = PROBLEM_REF)))
    @ApiResponse(responseCode = "409", description = "EQUIPMENT_HAS_ACTIVE_LOANS \"El equipo tiene préstamos "
            + "activos\"; CONCURRENT_MODIFICATION \"Otra operación modificó este registro. Actualiza e intenta de "
            + "nuevo\" (carrera con otra solicitud o aprobación).",
            content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(ref = PROBLEM_REF)))
    public EquipmentRetirementResponse retire(@PathVariable Long id, @AuthenticationPrincipal AuthenticatedUser user) {
        return equipmentService.retire(id, user.id());
    }
}
