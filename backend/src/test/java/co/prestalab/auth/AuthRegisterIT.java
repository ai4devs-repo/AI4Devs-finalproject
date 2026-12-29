package co.prestalab.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import co.prestalab.auth.repository.UserRepository;
import co.prestalab.support.AbstractMySqlIT;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/**
 * PLAB-45: POST /api/auth/register sobre el contexto completo con MySQL 8 real (Testcontainers). Cada prueba usa un
 * correo unico y un origen propio (remoteAddr) para no compartir el limitador; nunca se borra nada.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("dev")
@TestPropertySource(properties = "prestalab.auth.register-rate-limit.max-attempts=1000")
class AuthRegisterIT extends AbstractMySqlIT {

    private static final String URL = "/api/auth/register";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PasswordEncoder passwordEncoder;
    @MockitoSpyBean
    private UserRepository users;

    private static String uniqueEmail() {
        return "r" + UUID.randomUUID().toString().replace("-", "") + "@institucion.edu";
    }

    private static String body(String name, String email, String password) {
        return "{\"fullName\":\"%s\",\"email\":\"%s\",\"password\":\"%s\"}".formatted(name, email, password);
    }

    private static RequestPostProcessor from(String ip) {
        return request -> {
            request.setRemoteAddr(ip);
            return request;
        };
    }

    private static String ip() {
        return "198.51.100." + (int) (Math.random() * 250 + 1);
    }

    @Test
    void registersAStudentAndReturnsUserResponseWithoutSensitiveData() throws Exception {
        String email = uniqueEmail();

        mvc.perform(post(URL).with(from(ip())).contentType(MediaType.APPLICATION_JSON)
                        .content(body("Ana Pérez", email, "Clave2024")))
                .andExpect(status().isCreated())
                .andExpect(header().exists("X-Request-Id"))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.id").isNumber())
                .andExpect(jsonPath("$.fullName").value("Ana Pérez"))
                .andExpect(jsonPath("$.email").value(email))
                .andExpect(jsonPath("$.role").value("ESTUDIANTE"))
                .andExpect(jsonPath("$.password").doesNotExist())
                .andExpect(jsonPath("$.passwordHash").doesNotExist());

        Map<String, Object> row = jdbc.queryForMap(
                "SELECT role, password_hash, deleted_at FROM users WHERE email = ?", email);
        assertThat(row.get("role")).isEqualTo("ESTUDIANTE");
        assertThat((String) row.get("password_hash")).startsWith("$2").isNotEqualTo("Clave2024");
        assertThat(passwordEncoder.matches("Clave2024", (String) row.get("password_hash"))).isTrue();
        assertThat(row.get("deleted_at")).isNull();
    }

    @Test
    void normalizesTheEmailAndIgnoresAnyRoleSentInTheBody() throws Exception {
        String email = uniqueEmail();
        String json = "{\"fullName\":\"Mal Intencionado\",\"email\":\"  %s \",\"password\":\"Clave2024\","
                .formatted(email.toUpperCase()) + "\"role\":\"ADMIN\"}";

        mvc.perform(post(URL).with(from(ip())).contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.email").value(email))
                .andExpect(jsonPath("$.role").value("ESTUDIANTE"));

        assertThat(jdbc.queryForObject("SELECT role FROM users WHERE email = ?", String.class, email))
                .isEqualTo("ESTUDIANTE");
    }

    @Test
    void rejectsADuplicateEmailIgnoringCaseWithTheScenario2Message() throws Exception {
        String email = uniqueEmail();
        mvc.perform(post(URL).with(from(ip())).contentType(MediaType.APPLICATION_JSON)
                .content(body("Ana", email, "Clave2024"))).andExpect(status().isCreated());

        mvc.perform(post(URL).with(from(ip())).contentType(MediaType.APPLICATION_JSON)
                        .content(body("Otra Ana", email.toUpperCase(), "Otra2024x")))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("EMAIL_ALREADY_REGISTERED"))
                .andExpect(jsonPath("$.detail").value("Ya existe una cuenta asociada a ese correo"))
                .andExpect(jsonPath("$.title").value("Ya existe una cuenta asociada a ese correo"))
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.instance").value(URL))
                .andExpect(jsonPath("$.type").value("https://prestalab/errors/email-already-registered"))
                .andExpect(jsonPath("$.requestId").isString())
                .andExpect(jsonPath("$.timestamp").isString());

        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM users WHERE email = ?", Integer.class, email))
                .isEqualTo(1);
    }

    @Test
    void aSoftDeletedAccountStillHoldsTheEmail() throws Exception {
        String email = uniqueEmail();
        mvc.perform(post(URL).with(from(ip())).contentType(MediaType.APPLICATION_JSON)
                .content(body("Ana", email, "Clave2024"))).andExpect(status().isCreated());
        jdbc.update("UPDATE users SET deleted_at = NOW() WHERE email = ?", email);

        mvc.perform(post(URL).with(from(ip())).contentType(MediaType.APPLICATION_JSON)
                        .content(body("Ana", email, "Clave2024")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("EMAIL_ALREADY_REGISTERED"));
    }

    @Test
    void rejectsANonInstitutionalEmailWithTheScenario3Message() throws Exception {
        mvc.perform(post(URL).with(from(ip())).contentType(MediaType.APPLICATION_JSON)
                        .content(body("Ana", "ana@gmail.com", "Clave2024")))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.detail").value("La solicitud tiene datos inválidos"))
                .andExpect(jsonPath("$.errors", hasSize(1)))
                .andExpect(jsonPath("$.errors[0].field").value("email"))
                .andExpect(jsonPath("$.errors[0].message").value("Usa tu correo institucional"));

        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM users WHERE email = 'ana@gmail.com'", Integer.class))
                .isZero();
    }

    @Test
    void rejectsAWeakPasswordWithTheScenario4Message() throws Exception {
        mvc.perform(post(URL).with(from(ip())).contentType(MediaType.APPLICATION_JSON)
                        .content(body("Ana", uniqueEmail(), "abc123")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors[0].field").value("password"))
                .andExpect(jsonPath("$.errors[0].message")
                        .value("La contraseña debe tener al menos 8 caracteres, una letra y un número"))
                // Nunca devuelve el valor enviado.
                .andExpect(content().string(not(containsString("abc123"))));
    }

    @Test
    void reportsEveryInvalidFieldAtOnce() throws Exception {
        mvc.perform(post(URL).with(from(ip())).contentType(MediaType.APPLICATION_JSON)
                        .content(body("", "ana@gmail.com", "abc")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[*].field", containsInAnyOrder("fullName", "email", "password")));
    }

    @Test
    void rejectsAMalformedBodyWithoutLeakingParserDetails() throws Exception {
        mvc.perform(post(URL).with(from(ip())).contentType(MediaType.APPLICATION_JSON).content("{\"email\":"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"))
                .andExpect(jsonPath("$.detail").value("La solicitud no tiene un formato válido"));
    }

    @Test
    void onlyPostIsPublicOtherMethodsRequireAuthentication() throws Exception {
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(URL))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
    }

    @Test
    void concurrentRegistrationsOfTheSameEmailYieldOneAccountAndOnlyConflicts() throws Exception {
        String email = uniqueEmail();
        int threads = 8;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch go = new CountDownLatch(1);
        try {
            List<Future<MvcResult>> futures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                String origin = "192.0.2." + (i + 1);
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    go.await();
                    return mvc.perform(post(URL).with(from(origin)).contentType(MediaType.APPLICATION_JSON)
                            .content(body("Ana", email, "Clave2024"))).andReturn();
                }));
            }
            ready.await();
            go.countDown();

            int created = 0;
            for (Future<MvcResult> future : futures) {
                MvcResult result = future.get();
                int status = result.getResponse().getStatus();
                if (status == 201) {
                    created++;
                } else {
                    assertThat(status).as(result.getResponse().getContentAsString()).isEqualTo(409);
                    assertThat(result.getResponse().getContentAsString()).contains("EMAIL_ALREADY_REGISTERED")
                            .doesNotContain("DATA_CONFLICT").doesNotContain("uk_users_email");
                }
            }
            assertThat(created).isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM users WHERE email = ?", Integer.class, email))
                    .isEqualTo(1);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void theLosingSideOfARaceGetsEmailAlreadyRegisteredNotDataConflict() throws Exception {
        String email = uniqueEmail();
        mvc.perform(post(URL).with(from(ip())).contentType(MediaType.APPLICATION_JSON)
                .content(body("Ana", email, "Clave2024"))).andExpect(status().isCreated());
        // Simula que el segundo registro paso la comprobacion previa antes de que el primero confirmara.
        doReturn(false).when(users).existsByEmail(anyString());

        mvc.perform(post(URL).with(from(ip())).contentType(MediaType.APPLICATION_JSON)
                        .content(body("Ana", email, "Clave2024")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("EMAIL_ALREADY_REGISTERED"))
                .andExpect(jsonPath("$.detail").value("Ya existe una cuenta asociada a ese correo"))
                .andExpect(content().string(not(containsString("uk_users_email"))));
        org.mockito.Mockito.reset(users);

        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM users WHERE email = ?", Integer.class, email))
                .isEqualTo(1);
    }

    @Autowired
    private Clock clock;

    @Test
    void auditColumnsUseTheApplicationClock() throws Exception {
        String email = uniqueEmail();
        mvc.perform(post(URL).with(from(ip())).contentType(MediaType.APPLICATION_JSON)
                .content(body("Ana", email, "Clave2024"))).andExpect(status().isCreated());

        java.time.LocalDateTime createdAt = jdbc.queryForObject(
                "SELECT created_at FROM users WHERE email = ?", java.time.LocalDateTime.class, email);
        assertThat(createdAt).isBetween(java.time.LocalDateTime.now(clock).minusMinutes(1),
                java.time.LocalDateTime.now(clock).plusMinutes(1));
    }
}
