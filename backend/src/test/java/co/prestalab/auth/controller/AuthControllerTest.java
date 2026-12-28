package co.prestalab.auth.controller;

import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import co.prestalab.auth.dto.AuthResponse;
import co.prestalab.auth.dto.UserResponse;
import co.prestalab.auth.exception.InvalidCredentialsException;
import co.prestalab.auth.domain.LoginFailureReason;
import co.prestalab.auth.security.AuthProperties;
import co.prestalab.auth.security.ClientIpResolver;
import co.prestalab.auth.security.RefreshCookieFactory;
import co.prestalab.auth.security.SameOriginGuard;
import co.prestalab.auth.service.AuthService;
import co.prestalab.auth.service.RegistrationService;
import co.prestalab.shared.config.PrestaLabProperties;
import co.prestalab.shared.exception.ErrorCode;
import co.prestalab.shared.exception.GlobalExceptionHandler;
import co.prestalab.shared.exception.ProblemDetailFactory;
import co.prestalab.shared.exception.UnauthorizedException;
import co.prestalab.shared.security.AuthenticatedUser;
import co.prestalab.shared.security.Role;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.http.converter.json.Jackson2ObjectMapperBuilder;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.security.core.Authentication;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.web.method.annotation.AuthenticationPrincipalArgumentResolver;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.validation.beanvalidation.LocalValidatorFactoryBean;

/** Capa web del controlador sin Spring completo: cookie, origen, errores y validacion. */
@ExtendWith(MockitoExtension.class)
class AuthControllerTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-11-03T19:22:05Z"), ZoneId.of("America/Bogota"));
    private static final LocalDateTime REFRESH_EXPIRY = LocalDateTime.of(2026, 11, 3, 14, 52, 5);

    @Mock
    private AuthService authService;
    @Mock
    private RegistrationService registrationService;
    @Mock
    private ClientIpResolver clientIpResolver;

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        ObjectMapper mapper = Jackson2ObjectMapperBuilder.json()
                .featuresToDisable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS).build();
        LocalValidatorFactoryBean validator = new LocalValidatorFactoryBean();
        validator.afterPropertiesSet();
        AuthProperties props = AuthProperties.of(new AuthProperties.RegisterRateLimit(10, Duration.ofMinutes(15)), false);
        SameOriginGuard guard = new SameOriginGuard(new PrestaLabProperties("America/Bogota",
                new PrestaLabProperties.ServiceHours(LocalTime.of(8, 0), LocalTime.of(17, 0)),
                new PrestaLabProperties.ClockSettings(null, LocalTime.of(9, 0)),
                new PrestaLabProperties.Cors(List.of())));
        AuthController controller = new AuthController(registrationService, clientIpResolver, authService,
                new RefreshCookieFactory(props, CLOCK), guard);
        mvc = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new GlobalExceptionHandler(new ProblemDetailFactory(CLOCK, mapper)))
                .setMessageConverters(new MappingJackson2HttpMessageConverter(mapper))
                .setCustomArgumentResolvers(new AuthenticationPrincipalArgumentResolver())
                .setValidator(validator).build();
    }

    private static AuthService.SessionTokens tokens() {
        AuthResponse response = new AuthResponse("jwt-value", "Bearer",
                OffsetDateTime.parse("2026-11-03T14:37:05-05:00"), OffsetDateTime.parse("2026-11-03T15:22:05-05:00"),
                new AuthResponse.UserSummary(7L, "Ana Pérez", Role.ESTUDIANTE));
        return new AuthService.SessionTokens(response, "refresh-en-claro", REFRESH_EXPIRY);
    }

    private static final String LOGIN_BODY = "{\"email\":\"ana@institucion.edu\",\"password\":\"Clave2024\"}";

    @Test
    void loginReturnsTheAuthResponseAndSetsTheRefreshCookie() throws Exception {
        when(authService.login(any())).thenReturn(tokens());

        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content(LOGIN_BODY))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().string("Set-Cookie", containsString("prestalab_rt=refresh-en-claro")))
                .andExpect(header().string("Set-Cookie", containsString("HttpOnly")))
                .andExpect(header().string("Set-Cookie", containsString("Secure")))
                .andExpect(header().string("Set-Cookie", containsString("SameSite=Strict")))
                .andExpect(header().string("Set-Cookie", containsString("Path=/api/auth")))
                .andExpect(header().string("Set-Cookie", containsString("Max-Age=1800")))
                .andExpect(jsonPath("$.accessToken").value("jwt-value"))
                .andExpect(jsonPath("$.tokenType").value("Bearer"))
                .andExpect(jsonPath("$.expiresAt").value("2026-11-03T14:37:05-05:00"))
                .andExpect(jsonPath("$.sessionExpiresAt").value("2026-11-03T15:22:05-05:00"))
                .andExpect(jsonPath("$.user.id").value(7))
                .andExpect(jsonPath("$.user.role").value("ESTUDIANTE"))
                .andExpect(jsonPath("$.refreshToken").doesNotExist());
    }

    @Test
    void loginFailureIsTheGenericProblemWithoutExtensionsOrCookie() throws Exception {
        when(authService.login(any())).thenThrow(new InvalidCredentialsException(LoginFailureReason.UNKNOWN_EMAIL));

        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content(LOGIN_BODY))
                .andExpect(status().isUnauthorized())
                .andExpect(header().doesNotExist("Set-Cookie"))
                .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"))
                .andExpect(jsonPath("$.detail").value("Credenciales inválidas"))
                .andExpect(jsonPath("$.reason").doesNotExist());
    }

    @Test
    void loginValidatesOnlyPresenceAndLength() throws Exception {
        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"\",\"password\":\"" + "x".repeat(73) + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors[*].field", org.hamcrest.Matchers.hasItems("email", "password")));
        // Un correo mal formado no es un 400: termina en el mismo 401 generico (no revela que dato esta mal).
        when(authService.login(any())).thenThrow(new InvalidCredentialsException(LoginFailureReason.UNKNOWN_EMAIL));
        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"no-es-un-correo\",\"password\":\"abc\"}"))
                .andExpect(status().isUnauthorized());
        verify(authService, org.mockito.Mockito.times(1)).login(any());
    }

    @Test
    void refreshRotatesTheCookie() throws Exception {
        when(authService.refresh("viejo")).thenReturn(tokens());

        mvc.perform(post("/api/auth/refresh").cookie(new Cookie("prestalab_rt", "viejo")))
                .andExpect(status().isOk())
                .andExpect(header().string("Set-Cookie", containsString("prestalab_rt=refresh-en-claro")))
                .andExpect(jsonPath("$.accessToken").value("jwt-value"));
    }

    @Test
    void refreshFailureClearsTheCookieAndKeepsTheSpecificCode() throws Exception {
        when(authService.refresh("viejo")).thenThrow(new UnauthorizedException(ErrorCode.SESSION_REPLACED));

        mvc.perform(post("/api/auth/refresh").cookie(new Cookie("prestalab_rt", "viejo")))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("Set-Cookie", containsString("prestalab_rt=;")))
                .andExpect(header().string("Set-Cookie", containsString("Max-Age=0")))
                .andExpect(jsonPath("$.code").value("SESSION_REPLACED"))
                .andExpect(jsonPath("$.detail").value("Tu sesión fue cerrada porque iniciaste sesión en otro lugar"));
    }

    @Test
    void refreshWithoutCookieIsHandledByTheServiceAsExpired() throws Exception {
        when(authService.refresh(null)).thenThrow(new UnauthorizedException(ErrorCode.SESSION_EXPIRED));

        mvc.perform(post("/api/auth/refresh")).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("SESSION_EXPIRED"))
                .andExpect(header().string("Set-Cookie", containsString("Max-Age=0")));
    }

    @Test
    void refreshAndLogoutFromAForeignOriginAreForbiddenAndDoNotReachTheService() throws Exception {
        mvc.perform(post("/api/auth/refresh").header("Origin", "https://evil.example").header("Host", "prestalab.app")
                        .cookie(new Cookie("prestalab_rt", "viejo")))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
        mvc.perform(post("/api/auth/logout").header("Origin", "https://evil.example").header("Host", "prestalab.app")
                        .cookie(new Cookie("prestalab_rt", "viejo")))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
        verify(authService, never()).refresh(any());
        verify(authService, never()).logout(any());
    }

    @Test
    void logoutRevokesAndClearsTheCookieWith204EvenWithoutCookie() throws Exception {
        mvc.perform(post("/api/auth/logout").cookie(new Cookie("prestalab_rt", "vigente")))
                .andExpect(status().isNoContent())
                .andExpect(header().string("Set-Cookie", containsString("Max-Age=0")));
        verify(authService).logout("vigente");

        mvc.perform(post("/api/auth/logout")).andExpect(status().isNoContent())
                .andExpect(header().string("Set-Cookie", containsString("Max-Age=0")));
        verify(authService).logout(null);
    }

    @Test
    void meReturnsTheAccountOfThePrincipal() throws Exception {
        when(authService.me(7L)).thenReturn(new UserResponse(7L, "Ana Pérez", "ana@institucion.edu", Role.ESTUDIANTE));
        Authentication auth = new UsernamePasswordAuthenticationToken(new AuthenticatedUser(7L, Role.ESTUDIANTE), "n/a",
                List.of());

        org.springframework.security.core.context.SecurityContextHolder.getContext().setAuthentication(auth);
        try {
            mvc.perform(get("/api/auth/me"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.email").value("ana@institucion.edu"))
                    .andExpect(jsonPath("$.role").value("ESTUDIANTE"))
                    .andExpect(jsonPath("$.passwordHash").doesNotExist());
        } finally {
            org.springframework.security.core.context.SecurityContextHolder.clearContext();
        }
    }
}
