package co.prestalab.shared.web;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.servlet.HandlerMapping;

class RequestTraceFilterTest {

    private final RequestTraceFilter filter = new RequestTraceFilter();
    private final ListAppender<ILoggingEvent> appender = new ListAppender<>();
    private final Logger access = (Logger) LoggerFactory.getLogger("prestalab.access");

    @BeforeEach
    void setUp() {
        appender.start();
        access.addAppender(appender);
    }

    @AfterEach
    void tearDown() {
        access.detachAppender(appender);
        MDC.clear();
    }

    @Test
    void keepsAValidClientRequestIdAndEchoesIt() throws Exception {
        var request = new MockHttpServletRequest("GET", "/api/loans/5");
        request.addHeader("X-Request-Id", "9f1c2a7e-0b4d-4c55");
        var response = new MockHttpServletResponse();
        String[] seenInChain = new String[1];

        filter.doFilter(request, response, (req, res) -> seenInChain[0] = MDC.get("requestId"));

        assertThat(seenInChain[0]).isEqualTo("9f1c2a7e-0b4d-4c55");
        assertThat(response.getHeader("X-Request-Id")).isEqualTo("9f1c2a7e-0b4d-4c55");
    }

    @Test
    void replacesAnInvalidRequestIdWithAUuid() throws Exception {
        var request = new MockHttpServletRequest("GET", "/api/loans");
        request.addHeader("X-Request-Id", "corto");
        var response = new MockHttpServletResponse();

        filter.doFilter(request, response, (req, res) -> { });

        assertThat(response.getHeader("X-Request-Id"))
                .matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");
    }

    @Test
    void rejectsRequestIdsWithLineBreaksOrExcessLength() {
        assertThat(RequestTraceFilter.resolveRequestId("abc12345\nINFO fake")).hasSize(36);
        assertThat(RequestTraceFilter.resolveRequestId("a".repeat(65))).hasSize(36);
        assertThat(RequestTraceFilter.resolveRequestId("a".repeat(64))).hasSize(64);
        assertThat(RequestTraceFilter.resolveRequestId(null)).hasSize(36);
    }

    @Test
    void writesOneAccessLineWithoutQueryStringAndClearsMdc() throws Exception {
        var request = new MockHttpServletRequest("POST", "/api/loans/154/approval");
        request.setQueryString("password=secreto&email=a@b.co");
        request.addHeader("X-Request-Id", "req-12345678");
        request.addHeader("x-vercel-id", "iad1::abc");
        request.setAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE, "/api/loans/{id}/approval");
        FilterChain chain = (req, res) -> {
            ((MockHttpServletRequest) req).setAttribute(RequestTraceFilter.ATTR_USER_ID, 15L);
            ((MockHttpServletRequest) req).setAttribute(RequestTraceFilter.ATTR_ROLE, "ENCARGADO");
            ((MockHttpServletResponse) res).setStatus(200);
        };

        filter.doFilter(request, new MockHttpServletResponse(), chain);

        assertThat(appender.list).hasSize(1);
        String line = appender.list.get(0).getFormattedMessage();
        assertThat(line).startsWith("http_request method=POST path=/api/loans/154/approval "
                + "route=/api/loans/{id}/approval status=200 durationMs=");
        assertThat(line).contains("userId=15 role=ENCARGADO requestId=req-12345678 edgeId=iad1::abc");
        assertThat(line).doesNotContain("secreto").doesNotContain("a@b.co");
        assertThat(MDC.get("requestId")).isNull();
        assertThat(MDC.get("edgeId")).isNull();
    }

    @Test
    void logsDashesForAnonymousRequestsAndStillCleansWhenTheChainFails() {
        var request = new MockHttpServletRequest("GET", "/api/x");
        var response = new MockHttpServletResponse();

        try {
            filter.doFilter(request, response, (req, res) -> {
                throw new IllegalStateException("fallo");
            });
        } catch (Exception expected) {
            assertThat(expected).isInstanceOf(IllegalStateException.class);
        }

        assertThat(appender.list.get(0).getFormattedMessage()).contains("route=- ").contains("userId=- role=- ")
                .endsWith("edgeId=-");
        assertThat(MDC.get("requestId")).isNull();
    }
}
