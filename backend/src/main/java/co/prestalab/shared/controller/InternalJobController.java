package co.prestalab.shared.controller;

import co.prestalab.shared.service.InternalJobService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Tareas internas (ADR 0001, D-27). No usa {@code @PreAuthorize}: la protege {@code InternalJobAuthFilter} con el
 * secreto {@code CRON_SECRET} (en {@code Authorization: Bearer}); un token de usuario, de cualquier rol, no sirve.
 */
@RestController
@RequestMapping("/api/internal/jobs")
@RequiredArgsConstructor
@Tag(name = "Tareas internas", description = "Disparadores del cron; exigen el secreto CRON_SECRET, no un token de usuario.")
@SecurityRequirement(name = "cronSecret")
public class InternalJobController {

    static final String DAILY_GROUP = "daily";

    private final InternalJobService jobs;

    @Operation(summary = "Ejecutar las tareas diarias",
            description = "Revision de las 00:05 (America/Bogota): ejecuta el grupo `daily`. Idempotente.")
    @ApiResponse(responseCode = "204", description = "Todas las tareas terminaron")
    @ApiResponse(responseCode = "401", description = "Secreto ausente o incorrecto (`INVALID_CRON_SECRET`)")
    @ApiResponse(responseCode = "500", description = "Alguna tarea fallo (`INTERNAL_ERROR`); las demas se ejecutaron")
    @GetMapping("/daily")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void runDaily() {
        jobs.runGroup(DAILY_GROUP);
    }

    @Operation(summary = "Ejecutar una tarea por nombre",
            description = "Nombres: `daily-review` y `pickup-expiration`. Idempotente.")
    @ApiResponse(responseCode = "204", description = "La tarea termino")
    @ApiResponse(responseCode = "401", description = "Secreto ausente o incorrecto (`INVALID_CRON_SECRET`)")
    @ApiResponse(responseCode = "404", description = "No existe una tarea con ese nombre (`NOT_FOUND`)",
            content = @Content)
    @ApiResponse(responseCode = "500", description = "La tarea fallo (`INTERNAL_ERROR`)")
    @GetMapping("/{name}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void runByName(@PathVariable String name) {
        jobs.runByName(name);
    }
}
