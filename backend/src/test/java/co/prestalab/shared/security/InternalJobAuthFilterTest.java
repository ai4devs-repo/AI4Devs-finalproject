package co.prestalab.shared.security;

import static org.assertj.core.api.Assertions.assertThat;

import co.prestalab.shared.exception.ProblemDetailFactory;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class InternalJobAuthFilterTest {

    private static final String SECRET = "s3cr3t-value-for-tests";
    private final ProblemDetailFactory problems = new ProblemDetailFactory(
            Clock.fixed(Instant.parse("2031-06-10T14:00:00Z"), ZoneId.of("America/Bogota")),
            new ObjectMapper().registerModule(new JavaTimeModule()));

    private MockHttpServletResponse call(String configured, String uri, String authorization, MockFilterChain chain,
            MockHttpServletRequest[] seen) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", uri);
        request.setRequestURI(uri);
        if (authorization != null) {
            request.addHeader("Authorization", authorization);
        }
        MockHttpServletResponse response = new MockHttpServletResponse();
        new InternalJobAuthFilter(configured, problems).doFilter(request, response, chain);
        seen[0] = request;
        return response;
    }

    private MockHttpServletResponse call(String configured, String uri, String authorization) throws Exception {
        return call(configured, uri, authorization, new MockFilterChain(), new MockHttpServletRequest[1]);
    }

    @Test
    void validSecretMarksTheRequestAndContinues() throws Exception {
        MockHttpServletRequest[] seen = new MockHttpServletRequest[1];
        MockFilterChain chain = new MockFilterChain();

        MockHttpServletResponse response = call(SECRET, "/api/internal/jobs/daily", "Bearer " + SECRET, chain, seen);

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(chain.getRequest()).isNotNull();
        assertThat(seen[0].getAttribute(InternalJobAuthFilter.ATTR_AUTHORIZED)).isEqualTo(Boolean.TRUE);
    }

    @Test
    void missingWrongOrMalformedSecretIs401WithoutChallengeAndDoesNotContinue() throws Exception {
        for (String header : new String[] {null, "Bearer otro", "Bearer ", SECRET, "Basic " + SECRET}) {
            MockFilterChain chain = new MockFilterChain();
            MockHttpServletResponse response = call(SECRET, "/api/internal/jobs/daily", header, chain,
                    new MockHttpServletRequest[1]);

            assertThat(response.getStatus()).as("cabecera %s", header).isEqualTo(401);
            assertThat(response.getHeader("WWW-Authenticate")).isNull();
            assertThat(response.getContentAsString()).contains("INVALID_CRON_SECRET").contains("No autorizado")
                    .doesNotContain(SECRET);
            assertThat(chain.getRequest()).isNull();
        }
    }

    @Test
    void emptyConfiguredSecretRejectsEverythingEvenAnEmptyBearer() throws Exception {
        for (String configured : new String[] {"", "   ", null}) {
            assertThat(call(configured, "/api/internal/jobs/daily", "Bearer ").getStatus()).isEqualTo(401);
            assertThat(call(configured, "/api/internal/jobs/daily", "Bearer x").getStatus()).isEqualTo(401);
        }
    }

    @Test
    void otherPathsPassThroughUntouched() throws Exception {
        MockFilterChain chain = new MockFilterChain();

        MockHttpServletResponse response = call(SECRET, "/api/loans", null, chain, new MockHttpServletRequest[1]);

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(chain.getRequest()).isNotNull();
    }

    @Test
    void encodedInternalPathIsStillProtected() throws Exception {
        assertThat(call(SECRET, "/api/%69nternal/jobs/daily", null).getStatus()).isEqualTo(401);
    }
}
