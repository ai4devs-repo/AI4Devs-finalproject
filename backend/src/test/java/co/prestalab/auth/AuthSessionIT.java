package co.prestalab.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import co.prestalab.auth.entity.User;
import co.prestalab.auth.repository.RefreshTokenRepository;
import co.prestalab.auth.repository.UserRepository;
import co.prestalab.shared.security.Role;
import co.prestalab.support.AbstractMySqlIT;
import co.prestalab.support.MutableClock;
import com.jayway.jsonpath.JsonPath;
import jakarta.servlet.http.Cookie;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * PLAB-49 (HU-01b): inicio de sesion, renovacion, cierre, rol, sesion unica y corte por peticion sobre el contexto
 * completo con MySQL 8 real. El reloj es controlable (mismo bean para emision, validacion del JWT y auditoria): la
 * prueba lo adelanta para vencer sesiones sin esperar. Cada prueba crea sus cuentas; nunca se borra nada.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles({"dev", "it-support"})
@Import(AuthSessionIT.TestClockConfig.class)
class AuthSessionIT extends AbstractMySqlIT {

    private static final String PASSWORD = "Clave2024";
    private static final ZoneId BOGOTA = ZoneId.of("America/Bogota");

    @TestConfiguration
    static class TestClockConfig {
        @Bean
        @Primary
        MutableClock testClock() {
            return new MutableClock(Instant.now().truncatedTo(ChronoUnit.SECONDS), BOGOTA);
        }
    }

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private UserRepository users;
    @Autowired
    private PasswordEncoder passwordEncoder;
    @Autowired
    private MutableClock clock;
    @MockitoSpyBean
    private RefreshTokenRepository refreshTokens;

    /** Cuenta y sesion de una prueba. */
    private record Session(User user, String email, String accessToken, String refreshToken, Long sessionId) {}

    private User account(Role role) {
        String email = "u" + UUID.randomUUID().toString().replace("-", "") + "@institucion.edu";
        return users.saveAndFlush(User.provision("Cuenta " + role, email, passwordEncoder.encode(PASSWORD), role));
    }

    private static String loginBody(String email, String password) {
        return "{\"email\":\"%s\",\"password\":\"%s\"}".formatted(email, password);
    }

    private MvcResult doLogin(String email, String password) throws Exception {
        return mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content(loginBody(email, password))).andReturn();
    }

    private Session login(User user) throws Exception {
        MvcResult result = doLogin(user.getEmail(), PASSWORD);
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        return sessionOf(user, result);
    }

    private Session sessionOf(User user, MvcResult result) throws Exception {
        String body = result.getResponse().getContentAsString();
        String access = JsonPath.read(body, "$.accessToken");
        Cookie cookie = result.getResponse().getCookie("prestalab_rt");
        assertThat(cookie).isNotNull();
        Long sid = jdbc.queryForObject("SELECT id FROM refresh_tokens WHERE user_id = ? ORDER BY id DESC LIMIT 1",
                Long.class, user.getId());
        return new Session(user, user.getEmail(), access, cookie.getValue(), sid);
    }

    private Session loginAs(Role role) throws Exception {
        return login(account(role));
    }

    private MockHttpServletRequestBuilder bearer(MockHttpServletRequestBuilder request, String accessToken) {
        return request.header("Authorization", "Bearer " + accessToken);
    }

    private MvcResult refresh(String refreshToken) throws Exception {
        return mvc.perform(post("/api/auth/refresh").cookie(new Cookie("prestalab_rt", refreshToken))).andReturn();
    }

    private String code(MvcResult result) throws Exception {
        return JsonPath.read(result.getResponse().getContentAsString(), "$.code");
    }

    private Map<String, Object> row(Long sessionId) {
        return jdbc.queryForMap("SELECT * FROM refresh_tokens WHERE id = ?", sessionId);
    }

    private void advance(Duration duration) {
        clock.advance(duration);
    }

    // ---------------------------------------------------------------- login

    @Test
    void studentLoginReturnsTheAuthResponseAndAnHttpOnlyStrictCookie() throws Exception {
        User user = account(Role.ESTUDIANTE);

        MvcResult result = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(loginBody(user.getEmail().toUpperCase(), PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().exists("X-Request-Id"))
                .andExpect(jsonPath("$.tokenType").value("Bearer"))
                .andExpect(jsonPath("$.accessToken").isString())
                .andExpect(jsonPath("$.user.id").value(user.getId()))
                .andExpect(jsonPath("$.user.fullName").value("Cuenta ESTUDIANTE"))
                .andExpect(jsonPath("$.user.role").value("ESTUDIANTE"))
                .andExpect(jsonPath("$.user.email").doesNotExist())
                .andExpect(jsonPath("$.refreshToken").doesNotExist())
                .andReturn();

        String setCookie = result.getResponse().getHeader("Set-Cookie");
        assertThat(setCookie).contains("prestalab_rt=", "HttpOnly", "SameSite=Strict", "Path=/api/auth", "Max-Age=1800");
        String body = result.getResponse().getContentAsString();
        String expiresAt = JsonPath.read(body, "$.expiresAt");
        String sessionExpiresAt = JsonPath.read(body, "$.sessionExpiresAt");
        assertThat(expiresAt).endsWith("-05:00");
        assertThat(java.time.OffsetDateTime.parse(sessionExpiresAt))
                .isEqualTo(java.time.OffsetDateTime.parse(expiresAt).plusMinutes(45));
        // Solo el hash del refresh token queda guardado, nunca el token en claro.
        Session session = sessionOf(user, result);
        Map<String, Object> stored = row(session.sessionId());
        assertThat((byte[]) stored.get("token_hash")).hasSize(32);
        assertThat(new String((byte[]) stored.get("token_hash"), java.nio.charset.StandardCharsets.ISO_8859_1))
                .doesNotContain(session.refreshToken());
    }

    @Test
    void sessionLifetimeDependsOnTheRole() throws Exception {
        for (Role role : Role.values()) {
            Session session = loginAs(role);
            LocalDateTime created = (LocalDateTime) row(session.sessionId()).get("created_at");
            LocalDateTime max = (LocalDateTime) row(session.sessionId()).get("session_expires_at");
            assertThat(Duration.between(created, max)).as(role.name())
                    .isEqualTo(role == Role.ESTUDIANTE ? Duration.ofHours(1) : Duration.ofHours(8));
            assertThat((LocalDateTime) row(session.sessionId()).get("expires_at"))
                    .isEqualTo(created.plusMinutes(30));
        }
    }

    @Test
    void wrongPasswordUnknownEmailAndDisabledAccountGetTheSameGenericResponse() throws Exception {
        User active = account(Role.ESTUDIANTE);
        User disabled = account(Role.ESTUDIANTE);
        jdbc.update("UPDATE users SET deleted_at = ? WHERE id = ?", LocalDateTime.now(clock), disabled.getId());

        MvcResult wrongPassword = doLogin(active.getEmail(), "OtraClave99");
        MvcResult unknown = doLogin("nadie" + UUID.randomUUID() + "@institucion.edu", PASSWORD);
        MvcResult disabledAccount = doLogin(disabled.getEmail(), PASSWORD);
        MvcResult malformedEmail = doLogin("no-es-un-correo", PASSWORD);

        for (MvcResult result : List.of(wrongPassword, unknown, disabledAccount, malformedEmail)) {
            assertThat(result.getResponse().getStatus()).isEqualTo(401);
            assertThat(result.getResponse().getHeader("Set-Cookie")).isNull();
            assertThat(result.getResponse().getContentType()).contains("application/problem+json");
            Map<String, Object> problem = JsonPath.read(result.getResponse().getContentAsString(), "$");
            assertThat(problem).containsEntry("code", "INVALID_CREDENTIALS")
                    .containsEntry("detail", "Credenciales inválidas")
                    .containsEntry("title", "Credenciales inválidas")
                    .containsEntry("type", "https://prestalab/errors/invalid-credentials")
                    .containsEntry("instance", "/api/auth/login")
                    .containsOnlyKeys("type", "title", "status", "detail", "instance", "code", "requestId",
                            "timestamp");
        }
        // Un cuerpo identico salvo requestId y timestamp.
        assertThat(wrongPassword.getResponse().getContentAsString().replaceAll("\"(requestId|timestamp)\":\"[^\"]*\"", ""))
                .isEqualTo(unknown.getResponse().getContentAsString().replaceAll("\"(requestId|timestamp)\":\"[^\"]*\"", ""))
                .isEqualTo(disabledAccount.getResponse().getContentAsString()
                        .replaceAll("\"(requestId|timestamp)\":\"[^\"]*\"", ""));
    }

    @Test
    void loginRejectsEmptyFieldsWith400AndNothingElse() throws Exception {
        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content("{\"email\":\"\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors[*].field", org.hamcrest.Matchers.hasItems("email", "password")));
    }

    @Test
    void anExpiredOrInvalidBearerTokenNeverBlocksThePublicEndpoints() throws Exception {
        User user = account(Role.ESTUDIANTE);

        mvc.perform(post("/api/auth/login").header("Authorization", "Bearer basura.invalida.token")
                        .contentType(MediaType.APPLICATION_JSON).content(loginBody(user.getEmail(), PASSWORD)))
                .andExpect(status().isOk());
        mvc.perform(post("/api/auth/login").header("Authorization", "Bearer basura.invalida.token")
                        .contentType(MediaType.APPLICATION_JSON).content(loginBody(user.getEmail(), "Mala12345")))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"));
        mvc.perform(get("/api/actuator/health").header("Authorization", "Bearer basura")).andExpect(status().isOk());
    }

    // ---------------------------------------------------------------- /me y rol

    @Test
    void meReturnsTheAccountOfTheAccessToken() throws Exception {
        Session session = loginAs(Role.ENCARGADO);

        mvc.perform(bearer(get("/api/auth/me"), session.accessToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(session.user().getId()))
                .andExpect(jsonPath("$.email").value(session.email()))
                .andExpect(jsonPath("$.role").value("ENCARGADO"))
                .andExpect(jsonPath("$.passwordHash").doesNotExist());
    }

    @Test
    void withoutTokenOrWithABrokenOneTheAnswerIs401Unauthenticated() throws Exception {
        mvc.perform(get("/api/auth/me")).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"))
                .andExpect(jsonPath("$.detail").value("Debes iniciar sesión"));
        mvc.perform(bearer(get("/api/auth/me"), "no.es.un.jwt")).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
    }

    @Test
    void anExpiredAccessTokenIs401UnauthenticatedSoTheClientCanRefresh() throws Exception {
        Session session = loginAs(Role.ENCARGADO);
        advance(Duration.ofMinutes(16));

        mvc.perform(bearer(get("/api/auth/me"), session.accessToken())).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
        // La sesion sigue viva: renovar devuelve un access token que funciona.
        MvcResult renewed = refresh(session.refreshToken());
        assertThat(renewed.getResponse().getStatus()).isEqualTo(200);
        mvc.perform(bearer(get("/api/auth/me"), JsonPath.read(renewed.getResponse().getContentAsString(),
                "$.accessToken"))).andExpect(status().isOk());
    }

    @Test
    void roleSecurityRejectsAStudentOnManagementOperationsWith403() throws Exception {
        Session student = loginAs(Role.ESTUDIANTE);
        Session manager = loginAs(Role.ENCARGADO);

        mvc.perform(bearer(get("/api/it-support/manager"), student.accessToken())).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ACCESS_DENIED"))
                .andExpect(jsonPath("$.detail").value("Acceso denegado"));
        mvc.perform(bearer(get("/api/it-support/manager"), manager.accessToken())).andExpect(status().isOk());
        mvc.perform(bearer(get("/api/it-support/any"), student.accessToken())).andExpect(status().isOk());
    }

    // ---------------------------------------------------------------- refresh

    @Test
    void refreshRotatesTheTokenAndEachRefreshTokenWorksOnlyOnce() throws Exception {
        Session session = loginAs(Role.ESTUDIANTE);
        advance(Duration.ofMinutes(10));

        MvcResult renewed = refresh(session.refreshToken());

        assertThat(renewed.getResponse().getStatus()).isEqualTo(200);
        String next = renewed.getResponse().getCookie("prestalab_rt").getValue();
        assertThat(next).isNotEqualTo(session.refreshToken());
        assertThat(renewed.getResponse().getHeader("Set-Cookie")).contains("HttpOnly", "SameSite=Strict", "Max-Age=1800");
        Map<String, Object> stored = row(session.sessionId());
        assertThat(stored.get("rotation_count")).isEqualTo(1);
        assertThat((LocalDateTime) stored.get("expires_at"))
                .isEqualTo(((LocalDateTime) stored.get("last_rotated_at")).plusMinutes(30));
        // El token anterior ya no sirve: reutilizarlo revoca la sesion (posible robo).
        MvcResult reuse = refresh(session.refreshToken());
        assertThat(reuse.getResponse().getStatus()).isEqualTo(401);
        assertThat(code(reuse)).isEqualTo("SESSION_EXPIRED");
        assertThat(reuse.getResponse().getHeader("Set-Cookie")).contains("Max-Age=0");
        assertThat(row(session.sessionId()).get("revoke_reason")).isEqualTo("REUSE_DETECTED");
        // Tambien el token nuevo queda inutil y los access tokens dejan de funcionar.
        assertThat(code(refresh(next))).isEqualTo("SESSION_EXPIRED");
        mvc.perform(bearer(get("/api/auth/me"), session.accessToken())).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("SESSION_EXPIRED"));
    }

    @Test
    void refreshSlidesTheInactivityWindowAndExpiresAfter30MinutesWithoutRotation() throws Exception {
        Session session = loginAs(Role.ENCARGADO);
        advance(Duration.ofMinutes(25));
        MvcResult renewed = refresh(session.refreshToken());
        assertThat(renewed.getResponse().getStatus()).isEqualTo(200);
        String next = renewed.getResponse().getCookie("prestalab_rt").getValue();

        advance(Duration.ofMinutes(25));
        MvcResult stillAlive = refresh(next);
        assertThat(stillAlive.getResponse().getStatus()).isEqualTo(200);
        String last = stillAlive.getResponse().getCookie("prestalab_rt").getValue();

        advance(Duration.ofMinutes(31));
        MvcResult expired = refresh(last);

        assertThat(expired.getResponse().getStatus()).isEqualTo(401);
        assertThat(code(expired)).isEqualTo("SESSION_EXPIRED");
        assertThat(expired.getResponse().getHeader("Set-Cookie")).contains("Max-Age=0");
        // El cierre por vencimiento se confirma aunque la respuesta sea un 401.
        assertThat(row(session.sessionId()).get("revoke_reason")).isEqualTo("EXPIRED");
    }

    @Test
    void aStudentSessionEndsAfterOneHourEvenWithConstantActivity() throws Exception {
        Session session = loginAs(Role.ESTUDIANTE);
        String refreshToken = session.refreshToken();
        String lastAccess = session.accessToken();
        for (int i = 0; i < 2; i++) {
            advance(Duration.ofMinutes(25));
            MvcResult renewed = refresh(refreshToken);
            assertThat(renewed.getResponse().getStatus()).isEqualTo(200);
            refreshToken = renewed.getResponse().getCookie("prestalab_rt").getValue();
            lastAccess = JsonPath.read(renewed.getResponse().getContentAsString(), "$.accessToken");
        }
        // A los 50 min: el vencimiento deslizante se recorta a la vida maxima (60 min) y el access tambien.
        Map<String, Object> stored = row(session.sessionId());
        assertThat(stored.get("expires_at")).isEqualTo(stored.get("session_expires_at"));

        advance(Duration.ofMinutes(10).plusSeconds(5));

        mvc.perform(bearer(get("/api/auth/me"), lastAccess)).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("SESSION_EXPIRED"));
        MvcResult tooLate = refresh(refreshToken);
        assertThat(tooLate.getResponse().getStatus()).isEqualTo(401);
        assertThat(code(tooLate)).isEqualTo("SESSION_EXPIRED");
    }

    @Test
    void refreshWithoutCookieOrWithAnUnknownOneIsSessionExpiredAndClearsTheCookie() throws Exception {
        MvcResult none = mvc.perform(post("/api/auth/refresh")).andReturn();
        MvcResult unknown = refresh("desconocido-" + UUID.randomUUID());

        for (MvcResult result : List.of(none, unknown)) {
            assertThat(result.getResponse().getStatus()).isEqualTo(401);
            assertThat(code(result)).isEqualTo("SESSION_EXPIRED");
            assertThat(result.getResponse().getHeader("Set-Cookie")).contains("prestalab_rt=;", "Max-Age=0");
        }
    }

    @Test
    void refreshAndLogoutRejectAForeignOriginWith403AndDoNotRotate() throws Exception {
        Session session = loginAs(Role.ESTUDIANTE);

        mvc.perform(post("/api/auth/refresh").header("Origin", "https://evil.example").header("Host", "prestalab.app")
                        .cookie(new Cookie("prestalab_rt", session.refreshToken())))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
        mvc.perform(post("/api/auth/logout").header("Sec-Fetch-Site", "cross-site")
                        .cookie(new Cookie("prestalab_rt", session.refreshToken())))
                .andExpect(status().isForbidden());

        assertThat(row(session.sessionId()).get("rotation_count")).isEqualTo(0);
        assertThat(row(session.sessionId()).get("revoked_at")).isNull();
    }

    // ---------------------------------------------------------------- logout

    @Test
    void logoutRevokesTheSessionAndTheAccessTokenStopsWorkingAtOnce() throws Exception {
        Session session = loginAs(Role.ESTUDIANTE);

        MvcResult result = mvc.perform(post("/api/auth/logout").cookie(new Cookie("prestalab_rt", session.refreshToken())))
                .andExpect(status().isNoContent()).andReturn();

        assertThat(result.getResponse().getHeader("Set-Cookie")).contains("prestalab_rt=;", "Max-Age=0", "HttpOnly");
        assertThat(row(session.sessionId()).get("revoke_reason")).isEqualTo("LOGOUT");
        // El access token sigue siendo un JWT valido, pero ninguna peticion (ni lectura) pasa.
        mvc.perform(bearer(get("/api/auth/me"), session.accessToken())).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("SESSION_EXPIRED"))
                .andExpect(jsonPath("$.detail").value("Tu sesión expiró. Inicia sesión de nuevo"));
        mvc.perform(bearer(get("/api/it-support/any"), session.accessToken())).andExpect(status().isUnauthorized());
        assertThat(code(refresh(session.refreshToken()))).isEqualTo("SESSION_EXPIRED");
        // Idempotente.
        mvc.perform(post("/api/auth/logout").cookie(new Cookie("prestalab_rt", session.refreshToken())))
                .andExpect(status().isNoContent());
        mvc.perform(post("/api/auth/logout")).andExpect(status().isNoContent())
                .andExpect(header().string("Set-Cookie", containsString("Max-Age=0")));
        mvc.perform(post("/api/auth/logout").cookie(new Cookie("prestalab_rt", "desconocido")))
                .andExpect(status().isNoContent());
    }

    // ---------------------------------------------------------------- sesion unica (A-4)

    @Test
    void aNewLoginDisplacesThePreviousSessionWithoutAsking() throws Exception {
        User user = account(Role.ENCARGADO);
        Session first = login(user);

        Session second = login(user);

        assertThat(second.sessionId()).isNotEqualTo(first.sessionId());
        assertThat(row(first.sessionId()).get("revoke_reason")).isEqualTo("REPLACED");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM refresh_tokens WHERE user_id = ? AND revoked_at IS NULL",
                Integer.class, user.getId())).isEqualTo(1);
        mvc.perform(bearer(get("/api/auth/me"), first.accessToken())).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("SESSION_REPLACED"))
                .andExpect(jsonPath("$.detail").value("Tu sesión fue cerrada porque iniciaste sesión en otro lugar"));
        MvcResult oldRefresh = refresh(first.refreshToken());
        assertThat(oldRefresh.getResponse().getStatus()).isEqualTo(401);
        assertThat(code(oldRefresh)).isEqualTo("SESSION_REPLACED");
        // La nueva sesion no se ve afectada por el intento de la desplazada.
        mvc.perform(bearer(get("/api/auth/me"), second.accessToken())).andExpect(status().isOk());
        assertThat(refresh(second.refreshToken()).getResponse().getStatus()).isEqualTo(200);
    }

    @Test
    void loginClosesAnExpiredOpenSessionAsExpiredNotReplaced() throws Exception {
        User user = account(Role.ESTUDIANTE);
        Session first = login(user);
        advance(Duration.ofMinutes(40));

        Session second = login(user);

        assertThat(row(first.sessionId()).get("revoke_reason")).isEqualTo("EXPIRED");
        mvc.perform(bearer(get("/api/auth/me"), second.accessToken())).andExpect(status().isOk());
    }

    @Test
    void simultaneousLoginsOfTheSameAccountEndWithExactlyOneOpenSession() throws Exception {
        User user = account(Role.ENCARGADO);
        ExecutorService pool = Executors.newFixedThreadPool(3);
        try {
            List<Future<Integer>> futures = new ArrayList<>();
            for (int i = 0; i < 3; i++) {
                futures.add(pool.submit(() -> doLogin(user.getEmail(), PASSWORD).getResponse().getStatus()));
            }
            for (Future<Integer> future : futures) {
                assertThat(future.get()).isEqualTo(200);
            }
        } finally {
            pool.shutdownNow();
        }

        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM refresh_tokens WHERE user_id = ? AND revoked_at IS NULL",
                Integer.class, user.getId())).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM refresh_tokens WHERE user_id = ? "
                + "AND revoke_reason = 'REPLACED'", Integer.class, user.getId())).isEqualTo(2);
    }

    // ---------------------------------------------------------------- corte por peticion (D-20)

    @Test
    void aDeactivatedAccountLosesAccessOnTheNextRequestIncludingReads() throws Exception {
        Session session = loginAs(Role.ESTUDIANTE);
        mvc.perform(bearer(get("/api/it-support/any"), session.accessToken())).andExpect(status().isOk());

        jdbc.update("UPDATE users SET deleted_at = ? WHERE id = ?", LocalDateTime.now(clock), session.user().getId());

        mvc.perform(bearer(get("/api/it-support/any"), session.accessToken())).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("SESSION_INVALIDATED"))
                .andExpect(jsonPath("$.detail").value("Tu sesión ya no es válida. Inicia sesión de nuevo"));
        mvc.perform(bearer(get("/api/auth/me"), session.accessToken())).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("SESSION_INVALIDATED"));
        // La renovacion lo detecta aunque la baja no revocara la sesion y la revoca.
        MvcResult renewal = refresh(session.refreshToken());
        assertThat(renewal.getResponse().getStatus()).isEqualTo(401);
        assertThat(code(renewal)).isEqualTo("SESSION_INVALIDATED");
        assertThat(row(session.sessionId()).get("revoke_reason")).isEqualTo("ACCOUNT_DISABLED");
        // Y no puede volver a entrar: mismo mensaje generico.
        assertThat(code(doLogin(session.email(), PASSWORD))).isEqualTo("INVALID_CREDENTIALS");
    }

    @Test
    void aSessionClosedByAnAdminIsInvalidatedOnTheNextRequest() throws Exception {
        Session session = loginAs(Role.ESTUDIANTE);
        User admin = account(Role.ADMIN);
        jdbc.update("UPDATE refresh_tokens SET revoked_at = ?, revoke_reason = 'CLOSED_BY_ADMIN', revoked_by = ? "
                + "WHERE id = ?", LocalDateTime.now(clock), admin.getId(), session.sessionId());

        mvc.perform(bearer(get("/api/it-support/any"), session.accessToken())).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("SESSION_INVALIDATED"));
        assertThat(code(refresh(session.refreshToken()))).isEqualTo("SESSION_INVALIDATED");
    }

    @Test
    void anotherUsersSessionIdInTheTokenGrantsNothing() throws Exception {
        Session victim = loginAs(Role.ENCARGADO);
        Session attacker = loginAs(Role.ESTUDIANTE);
        // Cuenta del atacante con el sid de otra sesion: la consulta exige user_id = sub, no encuentra fila.
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM refresh_tokens WHERE id = ? AND user_id = ?",
                Integer.class, victim.sessionId(), attacker.user().getId())).isZero();
        assertThat(refreshTokens.findSessionStatus(victim.sessionId(), attacker.user().getId())).isEmpty();
    }

    @Test
    void theSessionCheckFailsClosedWith500WhenTheDatabaseFails() throws Exception {
        Session session = loginAs(Role.ENCARGADO);
        doThrow(new DataAccessResourceFailureException("base no disponible")).when(refreshTokens)
                .findSessionStatus(any(), any());

        MvcResult result = mvc.perform(bearer(get("/api/it-support/any"), session.accessToken()))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("INTERNAL_ERROR")).andReturn();

        assertThat(result.getResponse().getContentAsString()).doesNotContain("base no disponible");
    }

    // ---------------------------------------------------------------- riesgos de PLAB-48

    @Test
    void aMysqlCheckViolationIsA409DataConflictAndNotAServerError() throws Exception {
        Session session = loginAs(Role.ENCARGADO);

        mvc.perform(bearer(get("/api/it-support/check-violation/" + session.sessionId()), session.accessToken()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DATA_CONFLICT"))
                .andExpect(jsonPath("$.detail").value("No se pudo guardar por un conflicto de datos"));
    }

    @Test
    void connectionsWaitAtMostFiveSecondsForARowLock() {
        assertThat(jdbc.queryForObject("SELECT @@SESSION.innodb_lock_wait_timeout", Integer.class)).isEqualTo(5);
    }
}
