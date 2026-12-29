package co.prestalab.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import co.prestalab.support.AbstractMySqlIT;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/** PLAB-45: limite de intentos de registro por origen con tope de 3 y X-Forwarded-For de confianza (R-21). */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("dev")
@TestPropertySource(properties = {
        "prestalab.auth.register-rate-limit.max-attempts=3",
        "prestalab.auth.register-rate-limit.window=PT15M",
        "prestalab.auth.trust-forwarded-for=true"})
class AuthRegisterRateLimitIT extends AbstractMySqlIT {

    private static final String URL = "/api/auth/register";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;

    private static String uniqueEmail() {
        return "l" + UUID.randomUUID().toString().replace("-", "") + "@institucion.edu";
    }

    private MvcResult register(String forwardedFor, String email) throws Exception {
        return mvc.perform(post(URL).header("X-Forwarded-For", forwardedFor).contentType(MediaType.APPLICATION_JSON)
                .content("{\"fullName\":\"Ana\",\"email\":\"%s\",\"password\":\"Clave2024\"}".formatted(email)))
                .andReturn();
    }

    @Test
    void blocksTheOriginAfterTheLimitWith429RetryAfterAndNoDatabaseWork() throws Exception {
        String origin = "203.0.113.10, 10.9.9.9";
        for (int i = 0; i < 3; i++) {
            assertThat(register(origin, uniqueEmail()).getResponse().getStatus()).isEqualTo(201);
        }
        String blockedEmail = uniqueEmail();

        mvc.perform(post(URL).header("X-Forwarded-For", origin).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fullName\":\"Ana\",\"email\":\"%s\",\"password\":\"Clave2024\"}"
                                .formatted(blockedEmail)))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string("Retry-After", org.hamcrest.Matchers.matchesPattern("^([1-9]\\d{0,2})$")))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("TOO_MANY_ATTEMPTS"))
                .andExpect(jsonPath("$.detail").value("Demasiados intentos. Inténtalo de nuevo más tarde"))
                .andExpect(jsonPath("$.status").value(429))
                .andExpect(jsonPath("$.requestId").isString());

        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM users WHERE email = ?", Integer.class, blockedEmail))
                .isZero();
    }

    @Test
    void duplicatesAndSuccessesBothCountAndTheBlockAppliesBeforeLookingUpTheEmail() throws Exception {
        String origin = "203.0.113.20";
        String email = uniqueEmail();
        assertThat(register(origin, email).getResponse().getStatus()).isEqualTo(201);
        assertThat(register(origin, email).getResponse().getStatus()).isEqualTo(409);
        assertThat(register(origin, email).getResponse().getStatus()).isEqualTo(409);

        // Un correo ya registrado no revela nada una vez bloqueado el origen: 429 en lugar de 409.
        assertThat(register(origin, email).getResponse().getStatus()).isEqualTo(429);
    }

    @Test
    void anotherOriginIsNotAffectedAndOnlyTheFirstForwardedValueIsUsed() throws Exception {
        for (int i = 0; i < 3; i++) {
            register("203.0.113.30", uniqueEmail());
        }
        assertThat(register("203.0.113.30", uniqueEmail()).getResponse().getStatus()).isEqualTo(429);

        assertThat(register("203.0.113.31", uniqueEmail()).getResponse().getStatus()).isEqualTo(201);
        // Un cliente no evade el limite anadiendo valores a la derecha de la cabecera.
        assertThat(register("203.0.113.30, 8.8.8.8", uniqueEmail()).getResponse().getStatus()).isEqualTo(429);
    }
}
