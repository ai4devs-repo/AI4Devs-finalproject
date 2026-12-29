package co.prestalab.notifications.controller;

import co.prestalab.notifications.dto.NotificationResponse;
import co.prestalab.notifications.dto.UnreadCountResponse;
import co.prestalab.notifications.service.NotificationService;
import co.prestalab.shared.dto.PageResponse;
import co.prestalab.shared.security.AuthenticatedUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Alertas dentro de la aplicación (H-Alertas). Los tres roles; cada persona solo ve y lee las suyas. */
@RestController
@RequestMapping("/api/notifications")
@RequiredArgsConstructor
@Tag(name = "Alertas", description = "Alertas dentro de la aplicación para los tres roles.")
public class NotificationController {

    private static final String PROBLEM_JSON = "application/problem+json";
    private static final String PROBLEM_REF = "#/components/schemas/ProblemDetail";
    private static final String ANY_ROLE = "hasAnyRole('ESTUDIANTE', 'ENCARGADO', 'ADMIN')";

    private final NotificationService notificationService;

    @GetMapping
    @PreAuthorize(ANY_ROLE)
    @Operation(operationId = "listNotifications", summary = "Lista las alertas propias",
            description = "Alertas abiertas de la persona autenticada, más recientes primero (orden fijo por fecha de "
                    + "creación descendente). 20 por página, máximo 50.")
    @ApiResponse(responseCode = "200", description = "Página de alertas")
    @ApiResponse(responseCode = "401", description = "UNAUTHENTICATED \"Debes iniciar sesión\", o SESSION_INVALIDATED / "
            + "SESSION_REPLACED / SESSION_EXPIRED.",
            content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(ref = PROBLEM_REF)))
    public PageResponse<NotificationResponse> list(
            @Parameter(description = "Solo las no leídas") @RequestParam(defaultValue = "false") boolean unreadOnly,
            @Parameter(description = "Índice de página, desde 0") @RequestParam(defaultValue = "0") int page,
            @Parameter(description = "Tamaño de página, de 1 a 50") @RequestParam(
                    defaultValue = "20") int size,
            @AuthenticationPrincipal AuthenticatedUser user) {
        return notificationService.findMine(user.id(), unreadOnly, page, size);
    }

    @GetMapping("/unread-count")
    @PreAuthorize(ANY_ROLE)
    @Operation(operationId = "countUnreadNotifications", summary = "Cuenta las alertas sin leer propias",
            description = "Contador de la campana: alertas abiertas y sin leer de la persona autenticada.")
    @ApiResponse(responseCode = "200", description = "Cantidad de alertas sin leer")
    @ApiResponse(responseCode = "401", description = "UNAUTHENTICATED \"Debes iniciar sesión\", o SESSION_INVALIDATED / "
            + "SESSION_REPLACED / SESSION_EXPIRED.",
            content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(ref = PROBLEM_REF)))
    public UnreadCountResponse unreadCount(@AuthenticationPrincipal AuthenticatedUser user) {
        return notificationService.countUnread(user.id());
    }

    @PostMapping("/{id}/read")
    @PreAuthorize(ANY_ROLE)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(operationId = "markNotificationRead", summary = "Marca una alerta propia como leída",
            description = "Idempotente: leerla otra vez responde igual y conserva la primera fecha de lectura.")
    @ApiResponse(responseCode = "204", description = "Alerta leída")
    @ApiResponse(responseCode = "401", description = "UNAUTHENTICATED \"Debes iniciar sesión\", o SESSION_INVALIDATED / "
            + "SESSION_REPLACED / SESSION_EXPIRED.",
            content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(ref = PROBLEM_REF)))
    @ApiResponse(responseCode = "404", description = "NOTIFICATION_NOT_FOUND \"Alerta no encontrada\" (también si es "
            + "de otra persona).",
            content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(ref = PROBLEM_REF)))
    public void markRead(@PathVariable Long id, @AuthenticationPrincipal AuthenticatedUser user) {
        notificationService.markRead(id, user.id());
    }
}
