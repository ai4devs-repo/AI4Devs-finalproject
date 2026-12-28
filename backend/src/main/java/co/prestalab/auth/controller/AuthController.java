package co.prestalab.auth.controller;

import co.prestalab.auth.dto.RegisterRequest;
import co.prestalab.auth.dto.UserResponse;
import co.prestalab.auth.security.ClientIpResolver;
import co.prestalab.auth.service.RegistrationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Autenticacion. Endpoints publicos (lista blanca de ArchUnit, regla 6). Login, refresh y logout llegan con PLAB-49. */
@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
@Tag(name = "Autenticación", description = "Registro, inicio y cierre de sesión.")
public class AuthController {

    private static final String PROBLEM_JSON = "application/problem+json";
    private static final String PROBLEM_REF = "#/components/schemas/ProblemDetail";

    private final RegistrationService registrationService;
    private final ClientIpResolver clientIpResolver;

    @PostMapping("/register")
    @Operation(operationId = "register", summary = "Registra una cuenta de estudiante (HU-01a)",
            description = "Siempre crea una cuenta con rol ESTUDIANTE (el cuerpo no admite rol). El correo se guarda "
                    + "recortado y en minúsculas. Es la única excepción a la regla de no revelación: indica si el "
                    + "correo ya tiene cuenta. Límite por origen de conexión: 10 intentos cada 15 minutos.")
    @SecurityRequirements
    @ApiResponse(responseCode = "201", description = "Cuenta creada con rol ESTUDIANTE",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = UserResponse.class)))
    @ApiResponse(responseCode = "400", description = "VALIDATION_ERROR \"La solicitud tiene datos inválidos\" con "
            + "errors[] {field, message}: \"Usa tu correo institucional\", \"La contraseña debe tener al menos 8 "
            + "caracteres, una letra y un número\". MALFORMED_REQUEST si el cuerpo no es JSON válido.",
            content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(ref = PROBLEM_REF)))
    @ApiResponse(responseCode = "409", description = "EMAIL_ALREADY_REGISTERED \"Ya existe una cuenta asociada a ese "
            + "correo\" (incluye cuentas dadas de baja y registros simultáneos).",
            content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(ref = PROBLEM_REF)))
    @ApiResponse(responseCode = "429", description = "TOO_MANY_ATTEMPTS \"Demasiados intentos. Inténtalo de nuevo "
            + "más tarde\".",
            headers = @Header(name = "Retry-After", description = "Segundos hasta que se pueda reintentar.",
                    schema = @Schema(type = "integer")),
            content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(ref = PROBLEM_REF)))
    public ResponseEntity<UserResponse> register(@Valid @RequestBody RegisterRequest request,
            HttpServletRequest httpRequest) {
        UserResponse created = registrationService.register(request, clientIpResolver.resolve(httpRequest));
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }
}
