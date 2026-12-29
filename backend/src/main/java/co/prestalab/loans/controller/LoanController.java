package co.prestalab.loans.controller;

import co.prestalab.loans.dto.LoanEligibilityResponse;
import co.prestalab.loans.dto.LoanRejectionRequest;
import co.prestalab.loans.dto.LoanRequest;
import co.prestalab.loans.dto.LoanResponse;
import co.prestalab.loans.dto.LoanReturnRequest;
import co.prestalab.loans.dto.LoanReturnResponse;
import co.prestalab.loans.dto.LoanSummaryPageResponse;
import co.prestalab.loans.dto.LoanSummaryResponse;
import co.prestalab.loans.dto.LoansInboxSearchRequest;
import co.prestalab.loans.dto.MyLoansSearchRequest;
import co.prestalab.loans.service.LoanDecisionService;
import co.prestalab.loans.service.LoanDeliveryService;
import co.prestalab.loans.service.LoanReturnService;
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
 * Solicitud y consulta de prestamos (HU-04) y aprobacion o rechazo de solicitudes (HU-05a). Crear y listar "mis"
 * prestamos es solo del ESTUDIANTE; el detalle lo ve el titular, y ENCARGADO y ADMIN ven cualquiera, listan la bandeja y
 * aprueban o rechazan. Cancelar llega con su historia.
 */
@RestController
@RequestMapping("/api/loans")
@RequiredArgsConstructor
@Tag(name = "Préstamos", description = "Solicitud y consulta de préstamos.")
public class LoanController {

    private static final String PROBLEM_JSON = "application/problem+json";
    private static final String PROBLEM_REF = "#/components/schemas/ProblemDetail";
    private static final String STUDENT = "hasRole('ESTUDIANTE')";
    private static final String MANAGER = "hasAnyRole('ENCARGADO', 'ADMIN')";

    private final LoanService loanService;
    private final LoanDecisionService decisionService;
    private final LoanDeliveryService deliveryService;
    private final LoanReturnService returnService;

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

    @GetMapping
    @PreAuthorize(MANAGER)
    @Operation(operationId = "listLoans", summary = "Lista los préstamos (bandeja de ENCARGADO o ADMIN)",
            description = "Por defecto las solicitudes pendientes (`status` = SOLICITADO); una SOLICITADO con el inicio ya "
                    + "pasado no se lista porque ya no puede aprobarse. El rango `from`/`to` compara contra la fecha de "
                    + "inicio, extremos incluidos. Orden permitido en `sort`: `startDate` (por defecto, ascendente) y "
                    + "`createdAt`; el id desempata. Tamaño por defecto 20, máximo 50.")
    @ApiResponse(responseCode = "200", description = "Página de préstamos",
            content = @Content(mediaType = "application/json",
                    schema = @Schema(implementation = LoanSummaryPageResponse.class)))
    @ApiResponse(responseCode = "400", description = "VALIDATION_ERROR: `status` que no es un estado conocido, fecha mal "
            + "formada, `to` anterior a `from` u orden no permitido.",
            content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(ref = PROBLEM_REF)))
    @ApiResponse(responseCode = "403", description = "ACCESS_DENIED \"Acceso denegado\" (rol ESTUDIANTE).",
            content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(ref = PROBLEM_REF)))
    public PageResponse<LoanSummaryResponse> list(@Valid @ParameterObject LoansInboxSearchRequest filter,
            @ParameterObject @PageableDefault(size = 20) Pageable pageable) {
        return loanService.findInbox(filter.status(), filter.from(), filter.to(), pageable);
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

    @PostMapping("/{id}/approval")
    @PreAuthorize(MANAGER)
    @Operation(operationId = "approveLoan", summary = "Aprueba una solicitud (ENCARGADO o ADMIN)",
            description = "Solo SOLICITADO, dentro del horario de aprobaciones (8:00 AM a 5:00 PM, ambas incluidas) y con "
                    + "inicio no anterior a hoy. Comprueba la disponibilidad actual del rango efectivo (desde el inicio "
                    + "hasta el día en que vence el plazo de recogida o la fecha fin, el que sea posterior) con los "
                    + "equipos bloqueados, deja las unidades retenidas y calcula `pickupDeadline` (2 horas de servicio; "
                    + "un préstamo de 1 día aprobado después de las 3:00 PM tiene plazo hasta las 10:00 AM del día "
                    + "siguiente). Registra quién y cuándo. Sin cuerpo.")
    @ApiResponse(responseCode = "200", description = "Préstamo aprobado (incluye `pickupDeadline` y `approvedAt`)",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = LoanResponse.class)))
    @ApiResponse(responseCode = "403", description = "ACCESS_DENIED \"Acceso denegado\" (rol ESTUDIANTE).",
            content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(ref = PROBLEM_REF)))
    @ApiResponse(responseCode = "404", description = "LOAN_NOT_FOUND \"Préstamo no encontrado\".",
            content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(ref = PROBLEM_REF)))
    @ApiResponse(responseCode = "409", description = "LOAN_NOT_PENDING \"Solo se resuelven solicitudes pendientes\"; "
            + "LOAN_ALREADY_ENDED \"La solicitud ya terminó\"; LOAN_ALREADY_STARTED \"La solicitud ya inició\"; "
            + "OUTSIDE_APPROVAL_HOURS \"Las aprobaciones se hacen de 8:00 AM a 5:00 PM\"; INSUFFICIENT_UNITS "
            + "\"Unidades insuficientes\" con items[] {equipmentId, name, requested, available}; EQUIPMENT_UNAVAILABLE "
            + "\"Equipo no disponible\" (equipo en mantenimiento); CONCURRENT_MODIFICATION \"Otra operación modificó "
            + "este registro. Actualiza e intenta de nuevo\".",
            content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(ref = PROBLEM_REF)))
    public LoanResponse approve(@PathVariable Long id, @AuthenticationPrincipal AuthenticatedUser user) {
        return decisionService.approve(id, user);
    }

    @PostMapping("/{id}/rejection")
    @PreAuthorize(MANAGER)
    @Operation(operationId = "rejectLoan", summary = "Rechaza una solicitud con motivo (ENCARGADO o ADMIN)",
            description = "Solo SOLICITADO con el inicio de hoy o posterior. Un préstamo APROBADO no se rechaza "
                    + "manualmente. El motivo (10 a 250 caracteres) queda visible para el estudiante en `closureNote`.")
    @ApiResponse(responseCode = "200", description = "Préstamo rechazado",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = LoanResponse.class)))
    @ApiResponse(responseCode = "400", description = "VALIDATION_ERROR con errors[] {field: reason}: \"El motivo debe "
            + "tener entre 10 y 250 caracteres\". MALFORMED_REQUEST si el cuerpo no es JSON válido.",
            content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(ref = PROBLEM_REF)))
    @ApiResponse(responseCode = "403", description = "ACCESS_DENIED \"Acceso denegado\" (rol ESTUDIANTE).",
            content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(ref = PROBLEM_REF)))
    @ApiResponse(responseCode = "404", description = "LOAN_NOT_FOUND \"Préstamo no encontrado\".",
            content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(ref = PROBLEM_REF)))
    @ApiResponse(responseCode = "409", description = "LOAN_NOT_PENDING \"Solo se resuelven solicitudes pendientes\" "
            + "(también una SOLICITADO cuyo día de inicio ya pasó); CONCURRENT_MODIFICATION.",
            content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(ref = PROBLEM_REF)))
    public LoanResponse reject(@PathVariable Long id, @Valid @RequestBody LoanRejectionRequest request,
            @AuthenticationPrincipal AuthenticatedUser user) {
        return decisionService.reject(id, request.reason(), user);
    }

    @PostMapping("/{id}/delivery")
    @PreAuthorize(MANAGER)
    @Operation(operationId = "deliverLoan", summary = "Registra la entrega (ENCARGADO o ADMIN)",
            description = "Solo APROBADO y dentro del plazo de recogida, desde el día de inicio y dentro del horario de "
                    + "servicio (8:00 AM a 5:00 PM, ambas incluidas). Registra fecha, hora y encargado. Una entrega "
                    + "posterior a la fecha fin deja la fecha fin efectiva (`effectiveEndDate`) igual al día de la "
                    + "entrega. Las unidades siguen retenidas hasta la devolución. Sin cuerpo.")
    @ApiResponse(responseCode = "200", description = "Préstamo entregado (incluye `deliveredAt` y `effectiveEndDate`)",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = LoanResponse.class)))
    @ApiResponse(responseCode = "403", description = "ACCESS_DENIED \"Acceso denegado\" (rol ESTUDIANTE).",
            content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(ref = PROBLEM_REF)))
    @ApiResponse(responseCode = "404", description = "LOAN_NOT_FOUND \"Préstamo no encontrado\".",
            content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(ref = PROBLEM_REF)))
    @ApiResponse(responseCode = "409", description = "LOAN_NOT_APPROVED \"Solo se entregan préstamos aprobados\" "
            + "(también con el plazo de recogida vencido o ya entregado); LOAN_NOT_STARTED \"El préstamo aún no "
            + "inicia\"; SERVICE_NOT_STARTED \"El servicio inicia a las 8:00 AM\" (fuera del horario de servicio; el "
            + "texto para 5:01 PM a 7:59 AM es provisional, P-E2-4); INSUFFICIENT_UNITS \"Unidades insuficientes\" con "
            + "items[] {equipmentId, name, requested, available} (el total actual del equipo no cubre lo prestado); "
            + "CONCURRENT_MODIFICATION \"Otra operación modificó este registro. Actualiza e intenta de nuevo\".",
            content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(ref = PROBLEM_REF)))
    public LoanResponse deliver(@PathVariable Long id, @AuthenticationPrincipal AuthenticatedUser user) {
        return deliveryService.deliver(id, user);
    }

    @PostMapping("/{id}/return")
    @PreAuthorize(MANAGER)
    @Operation(operationId = "returnLoan", summary = "Registra la devolución (ENCARGADO o ADMIN)",
            description = "Solo ENTREGADO o VENCIDO. Devolución completa: un elemento por cada equipo del préstamo con "
                    + "sus unidades por condición (BUENO, CON_DESPERFECTOS, DANADO o PERDIDO) y la suma debe igualar lo prestado. La observación es "
                    + "obligatoria si la condición no es BUENO. Registra fecha, hora y encargado; las unidades dejan de "
                    + "estar retenidas de inmediato. Las unidades DANADO o PERDIDO se restan del "
                    + "total del equipo (puede quedar en 0, incluso si está en MANTENIMIENTO o dado de baja). "
                    + "`affectedApprovedLoans` lista los préstamos APROBADO con plazo de recogida vigente que piden más "
                    + "unidades que el nuevo total; es solo un aviso, no se rechazan.")
    @ApiResponse(responseCode = "200", description = "Préstamo devuelto (DEVUELTO, con `returnedAt` y `items[].returns`)",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = LoanReturnResponse.class)))
    @ApiResponse(responseCode = "400", description = "VALIDATION_ERROR con errors[] {field, message}: \"La observación es "
            + "obligatoria\" (items[n].lines[m].notes), \"La cantidad debe ser al menos 1\" (quantity), \"Este campo es "
            + "obligatorio\", \"No puede superar 500 caracteres\" (notes), \"Cada equipo solo puede aparecer una vez\", "
            + "\"Cada condición solo puede aparecer una vez\", \"El equipo no pertenece al préstamo\"; "
            + "RETURN_QUANTITIES_MISMATCH \"Las unidades indicadas no coinciden con las prestadas\"; MALFORMED_REQUEST "
            + "si el cuerpo no es JSON válido o la condición no está admitida (p. ej. \"DAÑADO\" con tilde). No cambia nada.",
            content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(ref = PROBLEM_REF)))
    @ApiResponse(responseCode = "403", description = "ACCESS_DENIED \"Acceso denegado\" (rol ESTUDIANTE).",
            content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(ref = PROBLEM_REF)))
    @ApiResponse(responseCode = "404", description = "LOAN_NOT_FOUND \"Préstamo no encontrado\".",
            content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(ref = PROBLEM_REF)))
    @ApiResponse(responseCode = "409", description = "LOAN_NOT_DELIVERED \"El préstamo no ha sido entregado\" "
            + "(también si ya fue devuelto, cancelado o rechazado); CONCURRENT_MODIFICATION \"Otra operación modificó "
            + "este registro. Actualiza e intenta de nuevo\".",
            content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(ref = PROBLEM_REF)))
    public LoanReturnResponse registerReturn(@PathVariable Long id, @Valid @RequestBody LoanReturnRequest request,
            @AuthenticationPrincipal AuthenticatedUser user) {
        return returnService.registerReturn(id, request, user);
    }
}
