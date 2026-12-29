package co.prestalab.shared.config;

import co.prestalab.shared.exception.ErrorCode;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.media.ArraySchema;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.IntegerSchema;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.ObjectSchema;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.media.StringSchema;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.responses.ApiResponses;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import io.swagger.v3.oas.models.servers.Server;
import java.util.Arrays;
import java.util.List;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Contrato OpenAPI comun (ADR 0001, 2.7): informacion, esquemas de seguridad, esquema {@code ProblemDetail} y las
 * respuestas 401, 403 y 500 comunes a toda operacion protegida. {@code info.version} sube una version menor por cada
 * historia que anade operaciones. Una operacion publica se declara con {@code @SecurityRequirements} vacio.
 */
@Configuration
public class OpenApiConfig {

    public static final String API_VERSION = "0.9.0";
    public static final String BEARER_AUTH = "bearerAuth";
    public static final String CRON_SECRET = "cronSecret";
    public static final String REFRESH_COOKIE = "refreshCookie";
    public static final String PROBLEM_DETAIL = "ProblemDetail";
    static final String PROBLEM_JSON = "application/problem+json";

    @Bean
    public OpenAPI prestaLabOpenApi() {
        return new OpenAPI()
                .info(new Info()
                        .title("PrestaLab API")
                        .version(API_VERSION)
                        .description("API REST de PrestaLab: préstamo de equipos y recursos académicos. "
                                + "Los errores usan application/problem+json (ProblemDetail) con `code` estable, "
                                + "`requestId` y `timestamp`; toda respuesta incluye la cabecera X-Request-Id. "
                                + "Novedades de la versión 0.9.0: alertas internas (`/api/notifications`), tareas "
                                + "internas del cron (`/api/internal/jobs`, esquema `cronSecret`), baja lógica de "
                                + "equipos (`DELETE /api/equipment/{id}`), devolución con estado DANADO o PERDIDO "
                                + "(`affectedApprovedLoans` en la respuesta de `POST /api/loans/{id}/return`) y "
                                + "`totalUnits` en la respuesta del equipo."))
                .servers(List.of(new Server().url("/")))
                .addSecurityItem(new SecurityRequirement().addList(BEARER_AUTH))
                .components(new Components()
                        .addSecuritySchemes(BEARER_AUTH, new SecurityScheme()
                                .type(SecurityScheme.Type.HTTP).scheme("bearer").bearerFormat("JWT")
                                .description("Access token JWT de vida corta (15 min)."))
                        .addSecuritySchemes(CRON_SECRET, new SecurityScheme()
                                .type(SecurityScheme.Type.HTTP).scheme("bearer")
                                .description("Secreto CRON_SECRET del cron en `Authorization: Bearer`; "
                                        + "solo para /api/internal/jobs. Un token de usuario no sirve."))
                        .addSecuritySchemes(REFRESH_COOKIE, new SecurityScheme()
                                .type(SecurityScheme.Type.APIKEY).in(SecurityScheme.In.COOKIE).name("prestalab_rt")
                                .description("Refresh token opaco en cookie HttpOnly (solo renovación y cierre de sesión).")));
    }

    @Bean
    public OpenApiCustomizer commonErrorsCustomizer() {
        return openApi -> {
            Components components = openApi.getComponents() == null ? new Components() : openApi.getComponents();
            openApi.setComponents(components);
            components.addSchemas(PROBLEM_DETAIL, problemDetailSchema());
            if (openApi.getPaths() == null) {
                return;
            }
            openApi.getPaths().values().forEach(path -> path.readOperations().forEach(OpenApiConfig::addCommonResponses));
        };
    }

    private static void addCommonResponses(Operation operation) {
        boolean isPublic = operation.getSecurity() != null && operation.getSecurity().isEmpty();
        ApiResponses responses = operation.getResponses() == null ? new ApiResponses() : operation.getResponses();
        operation.setResponses(responses);
        if (!isPublic) {
            responses.putIfAbsent("401", problem("No autenticado o sesión inválida (UNAUTHENTICATED, SESSION_EXPIRED, "
                    + "SESSION_REPLACED, SESSION_INVALIDATED)."));
            responses.putIfAbsent("403", problem("Rol sin permiso (ACCESS_DENIED): \"Acceso denegado\"."));
        }
        responses.putIfAbsent("500", problem("Error inesperado (INTERNAL_ERROR) con código de referencia."));
    }

    private static ApiResponse problem(String description) {
        return new ApiResponse().description(description).content(new Content().addMediaType(PROBLEM_JSON,
                new MediaType().schema(new Schema<>().$ref("#/components/schemas/" + PROBLEM_DETAIL))));
    }

    @SuppressWarnings("rawtypes")
    private static Schema<?> problemDetailSchema() {
        StringSchema code = new StringSchema();
        code.setEnum(Arrays.stream(ErrorCode.values()).map(Enum::name).toList());
        code.setDescription("Código estable del error; el frontend decide por este valor.");
        Schema<?> fieldErrors = new ArraySchema().items(new ObjectSchema()
                .addProperty("field", new StringSchema().description("Ruta del campo, p. ej. items[0].quantity"))
                .addProperty("message", new StringSchema()))
                .description("Mensajes por campo (VALIDATION_ERROR).");
        Schema<?> insufficient = new ArraySchema().items(new ObjectSchema()
                .addProperty("equipmentId", new IntegerSchema().format("int64"))
                .addProperty("name", new StringSchema())
                .addProperty("requested", new IntegerSchema())
                .addProperty("available", new IntegerSchema()))
                .description("Equipos sin unidades suficientes (INSUFFICIENT_UNITS).");
        ObjectSchema schema = new ObjectSchema();
        schema.setDescription("Error en formato RFC 7807 (application/problem+json) con extensiones propias.");
        schema.addProperty("type", new StringSchema().description("https://prestalab/errors/<code-en-kebab>")
                .example("https://prestalab/errors/insufficient-units"));
        schema.addProperty("title", new StringSchema());
        schema.addProperty("status", new IntegerSchema());
        schema.addProperty("detail", new StringSchema().description("Texto para la persona usuaria."));
        schema.addProperty("instance", new StringSchema().description("Ruta de la petición.").example("/api/loans"));
        schema.addProperty("code", code);
        schema.addProperty("requestId", new StringSchema().description("Valor de X-Request-Id; código de referencia."));
        schema.addProperty("timestamp", new StringSchema().format("date-time"));
        schema.addProperty("errors", fieldErrors);
        schema.addProperty("items", insufficient);
        schema.setRequired(List.of("type", "title", "status", "detail", "instance", "code", "requestId", "timestamp"));
        return schema;
    }
}
