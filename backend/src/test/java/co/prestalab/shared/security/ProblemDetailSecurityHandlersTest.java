package co.prestalab.shared.security;

import static org.assertj.core.api.Assertions.assertThat;

import co.prestalab.shared.exception.ProblemDetailFactory;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.http.converter.json.Jackson2ObjectMapperBuilder;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.BadCredentialsException;

class ProblemDetailSecurityHandlersTest {

    private final ObjectMapper mapper = Jackson2ObjectMapperBuilder.json()
            .featuresToDisable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS).build();
    private ProblemDetailFactory factory;

    @BeforeEach
    void setUp() {
        MDC.put(ProblemDetailFactory.MDC_REQUEST_ID, "req-12345678");
        factory = new ProblemDetailFactory(
                Clock.fixed(Instant.parse("2026-11-03T19:22:05Z"), ZoneId.of("America/Bogota")), mapper);
    }

    @AfterEach
    void tearDown() {
        MDC.clear();
    }

    @Test
    void entryPointWrites401WithAllMandatoryProperties() throws Exception {
        var request = new MockHttpServletRequest("GET", "/api/loans");
        request.setQueryString("token=secreto");
        var response = new MockHttpServletResponse();

        new ProblemDetailAuthenticationEntryPoint(factory)
                .commence(request, response, new BadCredentialsException("x"));

        JsonNode body = mapper.readTree(response.getContentAsString());
        assertThat(response.getStatus()).isEqualTo(401);
        assertThat(response.getContentType()).startsWith("application/problem+json");
        assertThat(body.get("code").asText()).isEqualTo("UNAUTHENTICATED");
        assertThat(body.get("detail").asText()).isEqualTo("Debes iniciar sesión");
        assertThat(body.get("title").asText()).isEqualTo("Debes iniciar sesión");
        assertThat(body.get("type").asText()).isEqualTo("https://prestalab/errors/unauthenticated");
        assertThat(body.get("status").asInt()).isEqualTo(401);
        assertThat(body.get("instance").asText()).isEqualTo("/api/loans");
        assertThat(body.get("requestId").asText()).isEqualTo("req-12345678");
        assertThat(body.get("timestamp").asText()).isEqualTo("2026-11-03T14:22:05-05:00");
        assertThat(response.getContentAsString()).doesNotContain("secreto");
    }

    @Test
    void accessDeniedHandlerWrites403() throws Exception {
        var request = new MockHttpServletRequest("DELETE", "/api/users/3");
        var response = new MockHttpServletResponse();

        new ProblemDetailAccessDeniedHandler(factory).handle(request, response, new AccessDeniedException("x"));

        JsonNode body = mapper.readTree(response.getContentAsString());
        assertThat(response.getStatus()).isEqualTo(403);
        assertThat(body.get("code").asText()).isEqualTo("ACCESS_DENIED");
        assertThat(body.get("detail").asText()).isEqualTo("Acceso denegado");
    }

    @Test
    void roleAuthorityHasPrefix() {
        assertThat(Role.ENCARGADO.authority()).isEqualTo("ROLE_ENCARGADO");
        assertThat(new AuthenticatedUser(7L, Role.ADMIN).role()).isEqualTo(Role.ADMIN);
    }
}
