package co.prestalab.loans.controller;

import co.prestalab.loans.dto.LoanEligibilityResponse;
import co.prestalab.loans.dto.LoanRequest;
import co.prestalab.loans.dto.LoanResponse;
import co.prestalab.loans.dto.LoanSummaryPageResponse;
import co.prestalab.loans.dto.LoanSummaryResponse;
import co.prestalab.loans.dto.MyLoansSearchRequest;
import co.prestalab.loans.service.LoanService;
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
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Solicitud y consulta de prestamos (HU-04). Crear y listar "mis" prestamos es solo del ESTUDIANTE; el detalle lo ve el
 * titular, y ENCARGADO y ADMIN ven cualquiera. Aprobar, entregar, devolver y cancelar llegan con sus historias.
 */
@RestController
@RequestMapping("/api/loans")
@RequiredArgsConstructor
@Tag(name = "Préstamos", description = "Solicitud y consulta de préstamos.")
public class LoanController {

    private static final String PROBLEM_JSON = "application/problem+json";
    private static final String PROBLEM_REF = "#/components/schemas/ProblemDetail";
    private static final String STUDENT = "hasRole('ESTUDIANTE')";

    private final LoanService loanService;

    @PostMapping
    @PreAuthorize(STUDENT)
    @Operation(operationId = "createLoan", summary = "Crea una solicitud de préstamo (rol ESTUDIANTE)",
            description = "La solicitud se registra completa o no se registra. Nace en SOLICITADO y no retiene unidades "
                    + "hasta ser aprobada. El titular es siempre quien envía la petición. Máximo 3 préstamos en curso "
                    + "por estudiante (las SOLICITADO cuentan). Rango de máximo 7 días contando ambos extremos; se "
                    + "permite iniciar el mismo día. Un estudiante con un préstamo VENCIDO sin devolver no puede "
                    + "solicitar.")
    @ApiResponse(responseCode = "201", description = "Préstamo creado en estado SOLICITADO",
            headers = @Header(name = "Location", description = "URL del préstamo creado",
                    schema = @Schema(type = "string", example = "/api/loans/154")),
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = LoanResponse.class)))
    @ApiResponse(responseCode = "400", description = "VALIDATION_ERROR con errors[] {field, message}: \"La cantidad debe "
            + "ser al menos 1\" (items[n].quantity), \"La fecha fin no puede ser anterior a la fecha inicio\" y \"El rango "
            + "máximo es de 7 días\" (endDate), \"La fecha de inicio no puede ser anterior a hoy\" (startDate), \"Este "
            + "campo es obligatorio\" y \"Cada equipo solo puede aparecer una vez\" (items[n].equipmentId). "
            + "MALFORMED_REQUEST si el cuerpo no es JSON válido. No se crea nada.",
            content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(ref = PROBLEM_REF)))
    @ApiResponse(responseCode = "401", description = "UNAUTHENTICATED \"Debes iniciar sesión\", o SESSION_INVALIDATED / "
            + "SESSION_REPLACED / SESSION_EXPIRED. Una cuenta dada de baja justo antes de crear la solicitud recibe "
            + "SESSION_INVALIDATED y no se crea nada.",
            content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(ref = PROBLEM_REF)))
    @ApiResponse(responseCode = "409", description = "INSUFFICIENT_UNITS \"Unidades insuficientes\" con items[] "
            + "{equipmentId, name, requested, available}; EQUIPMENT_UNAVAILABLE \"Equipo no disponible\" (en "
            + "mantenimiento, dado de baja o inexistente); LOAN_LIMIT_REACHED \"Ya tienes 3 préstamos en curso\"; "
            + "OVERDUE_LOAN_PENDING \"Tienes un préstamo vencido pendiente de devolución\"; CONCURRENT_MODIFICATION "
            + "\"Otra operación modificó este registro. Actualiza e intenta de nuevo\" (espera de bloqueo agotada).",
            content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(ref = PROBLEM_REF)))
    public ResponseEntity<LoanResponse> create(@Valid @RequestBody LoanRequest request,
            @AuthenticationPrincipal AuthenticatedUser user) {
        LoanResponse created = loanService.create(request, user.id());
        return ResponseEntity.created(URI.create("/api/loans/" + created.id())).body(created);
    }

    @GetMapping("/mine")
    @PreAuthorize(STUDENT)
    @Operation(operationId = "listMyLoans", summary = "Lista mis préstamos (rol ESTUDIANTE)",
            description = "Solo los del titular, con su estado guardado y, si fue rechazado o cancelado, el motivo "
                    + "visible en `closureNote`. Filtro opcional por `status`. Orden permitido en `sort`: `createdAt` "
                    + "(por defecto, descendente) y `startDate`; el id desempata. Tamaño por defecto 20, máximo 50.")
    @ApiResponse(responseCode = "200", description = "Página de préstamos del titular",
            content = @Content(mediaType = "application/json",
                    schema = @Schema(implementation = LoanSummaryPageResponse.class)))
    @ApiResponse(responseCode = "400", description = "VALIDATION_ERROR: `status` que no es un estado conocido (\"El valor "
            + "no es válido\") u orden no permitido.",
            content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(ref = PROBLEM_REF)))
    public PageResponse<LoanSummaryResponse> mine(@Valid @ParameterObject MyLoansSearchRequest filter,
            @ParameterObject @PageableDefault(size = 20) Pageable pageable,
            @AuthenticationPrincipal AuthenticatedUser user) {
        return loanService.findMine(user.id(), filter.status(), pageable);
    }

    @GetMapping("/mine/eligibility")
    @PreAuthorize(STUDENT)
    @Operation(operationId = "getMyEligibility", summary = "Cupo del estudiante para solicitar (rol ESTUDIANTE)",
            description = "Préstamos en curso frente al límite de 3 y si tiene un préstamo VENCIDO sin devolver. El "
                    + "bloqueo por sanción (`blockedUntil`) llega con SH-03.")
    @ApiResponse(responseCode = "200", description = "Elegibilidad del estudiante",
            content = @Content(mediaType = "application/json",
                    schema = @Schema(implementation = LoanEligibilityResponse.class)))
    public LoanEligibilityResponse eligibility(@AuthenticationPrincipal AuthenticatedUser user) {
        return loanService.eligibility(user.id());
    }

    @GetMapping("/{id}")
    @PreAuthorize("isAuthenticated()")
    @Operation(operationId = "getLoan", summary = "Detalle de un préstamo (titular, ENCARGADO o ADMIN)",
            description = "Incluye ítems, hitos, motivo visible e historial de estados. Un ESTUDIANTE que consulta un "
                    + "préstamo ajeno recibe el mismo 404 que si no existiera; ENCARGADO y ADMIN ven cualquiera.")
    @ApiResponse(responseCode = "200", description = "Préstamo",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = LoanResponse.class)))
    @ApiResponse(responseCode = "404", description = "LOAN_NOT_FOUND \"Préstamo no encontrado\" (también para un préstamo "
            + "ajeno consultado por un ESTUDIANTE).",
            content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(ref = PROBLEM_REF)))
    public LoanResponse get(@PathVariable Long id, @AuthenticationPrincipal AuthenticatedUser user) {
        return loanService.findById(id, user);
    }
}
