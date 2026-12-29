package co.prestalab.auth.controller;

import co.prestalab.auth.dto.AuthResponse;
import co.prestalab.auth.dto.LoginRequest;
import co.prestalab.auth.dto.RegisterRequest;
import co.prestalab.auth.dto.UserResponse;
import co.prestalab.auth.security.ClientIpResolver;
import co.prestalab.auth.security.RefreshCookieFactory;
import co.prestalab.auth.security.SameOriginGuard;
import co.prestalab.auth.service.AuthService;
import co.prestalab.auth.service.RegistrationService;
import co.prestalab.shared.exception.UnauthorizedException;
import co.prestalab.shared.security.AuthenticatedUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Autenticacion. Registro, login, refresh y logout son publicos (lista blanca de ArchUnit, regla 6). */
@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
@Tag(name = "Autenticación", description = "Registro, inicio y cierre de sesión.")
public class AuthController {

    private static final String PROBLEM_JSON = "application/problem+json";
    private static final String PROBLEM_REF = "#/components/schemas/ProblemDetail";

    private final RegistrationService registrationService;
    private final ClientIpResolver clientIpResolver;
    private final AuthService authService;
    private final RefreshCookieFactory cookies;
    private final SameOriginGuard sameOriginGuard;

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

    @PostMapping("/login")
    @Operation(operationId = "login", summary = "Inicia sesión (HU-01b)",
            description = "Valida las credenciales, crea la sesión y fija la cookie `prestalab_rt` (refresh token "
                    + "HttpOnly). Credenciales incorrectas, correo inexistente y cuenta dada de baja devuelven el mismo "
                    + "401 \"Credenciales inválidas\" y tardan lo mismo (comparación BCrypt en todos los casos). No "
                    + "valida el formato ni el dominio del correo, solo presencia y longitud máxima. Vida máxima de la "
                    + "sesión: 1 h ESTUDIANTE, 8 h ENCARGADO y ADMIN. Si ya hay otra sesión vigente, este inicio de "
                    + "sesión la desplaza sin preguntar (la otra recibe SESSION_REPLACED); la confirmación con "
                    + "ACTIVE_SESSION_EXISTS llega con SH-10.")
    @SecurityRequirements
    @ApiResponse(responseCode = "200", description = "Sesión iniciada; fija la cookie prestalab_rt",
            headers = @Header(name = "Set-Cookie", description = "prestalab_rt=<token>; HttpOnly; Secure; "
                    + "SameSite=Strict; Path=/api/auth; Max-Age=<segundos hasta su vencimiento>",
                    schema = @Schema(type = "string")),
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = AuthResponse.class)))
    @ApiResponse(responseCode = "400", description = "VALIDATION_ERROR, solo por campos vacíos o demasiado largos.",
            content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(ref = PROBLEM_REF)))
    @ApiResponse(responseCode = "401", description = "INVALID_CREDENTIALS \"Credenciales inválidas\". Idéntico para "
            + "contraseña incorrecta, correo inexistente y cuenta dada de baja, sin extensiones.",
            content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(ref = PROBLEM_REF)))
    public ResponseEntity<AuthResponse> login(@Valid @RequestBody LoginRequest request) {
        return withCookie(authService.login(request));
    }

    @PostMapping("/refresh")
    @Operation(operationId = "refresh", summary = "Renueva el access token y rota el refresh token",
            description = "Sin cuerpo. Usa la cookie `prestalab_rt`; cada refresh token sirve una sola vez y el nuevo "
                    + "llega en la cookie. Presentar uno ya rotado (reutilización) revoca la sesión. Rechaza con 403 "
                    + "toda petición cuyo `Origin` no sea el propio sitio. Ante cualquier 401 la cookie se borra.")
    @SecurityRequirement(name = "refreshCookie")
    @ApiResponse(responseCode = "200", description = "Sesión renovada; cookie rotada",
            headers = @Header(name = "Set-Cookie", description = "prestalab_rt rotada (mismos atributos que en login)",
                    schema = @Schema(type = "string")),
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = AuthResponse.class)))
    @ApiResponse(responseCode = "401", description = "SESSION_EXPIRED \"Tu sesión expiró. Inicia sesión de nuevo\" "
            + "(cookie ausente o desconocida, vencida por inactividad o vida máxima, cerrada por el usuario o "
            + "reutilizada); SESSION_REPLACED \"Tu sesión fue cerrada porque iniciaste sesión en otro lugar\"; "
            + "SESSION_INVALIDATED \"Tu sesión ya no es válida. Inicia sesión de nuevo\" (cerrada por un ADMIN o "
            + "cuenta dada de baja). La cookie se borra (Max-Age=0).",
            content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(ref = PROBLEM_REF)))
    @ApiResponse(responseCode = "403", description = "ACCESS_DENIED \"Acceso denegado\" por Origin ajeno.",
            content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(ref = PROBLEM_REF)))
    public ResponseEntity<AuthResponse> refresh(
            @CookieValue(name = RefreshCookieFactory.COOKIE_NAME, required = false) String refreshToken,
            HttpServletRequest request, HttpServletResponse response) {
        sameOriginGuard.check(request);
        try {
            return withCookie(authService.refresh(refreshToken));
        } catch (UnauthorizedException ex) {
            response.addHeader(HttpHeaders.SET_COOKIE, cookies.clear().toString());
            throw ex;
        }
    }

    @PostMapping("/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(operationId = "logout", summary = "Cierra la sesión",
            description = "Usa la cookie `prestalab_rt` si viene (es opcional). Revoca la sesión en el servidor y borra "
                    + "la cookie. Es idempotente: sin cookie o con una cookie inválida también responde 204. Tras el cierre, el access token anterior deja de "
                    + "funcionar en la siguiente petición (SESSION_EXPIRED). Rechaza con 403 un `Origin` ajeno.")
    @SecurityRequirements
    @ApiResponse(responseCode = "204", description = "Sesión cerrada; cookie borrada (Max-Age=0)",
            headers = @Header(name = "Set-Cookie", description = "prestalab_rt vacía con Max-Age=0",
                    schema = @Schema(type = "string")))
    @ApiResponse(responseCode = "403", description = "ACCESS_DENIED \"Acceso denegado\" por Origin ajeno.",
            content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(ref = PROBLEM_REF)))
    public void logout(@CookieValue(name = RefreshCookieFactory.COOKIE_NAME, required = false) String refreshToken,
            HttpServletRequest request, HttpServletResponse response) {
        sameOriginGuard.check(request);
        authService.logout(refreshToken);
        response.addHeader(HttpHeaders.SET_COOKIE, cookies.clear().toString());
    }

    @GetMapping("/me")
    @PreAuthorize("isAuthenticated()")
    @Operation(operationId = "me", summary = "Devuelve la cuenta autenticada",
            description = "Cualquier rol con sesión vigente. La comprobación de cuenta activa y sesión vigente la hace "
                    + "el servidor en toda petición autenticada.")
    @ApiResponse(responseCode = "200", description = "Datos de la cuenta",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = UserResponse.class)))
    public UserResponse me(@AuthenticationPrincipal AuthenticatedUser user) {
        return authService.me(user.id());
    }

    private ResponseEntity<AuthResponse> withCookie(AuthService.SessionTokens tokens) {
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, cookies.issue(tokens.refreshToken(), tokens.refreshExpiresAt()).toString())
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .body(tokens.response());
    }
}
