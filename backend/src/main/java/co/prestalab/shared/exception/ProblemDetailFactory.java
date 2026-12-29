package co.prestalab.shared.exception;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.slf4j.MDC;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.stereotype.Component;
import org.springframework.web.util.UriComponentsBuilder;

/**
 * Unica fabrica de {@link ProblemDetail} (ADR 0001, 2.2 y 3.4): la usan el advice y los manejadores de filtros
 * (401 y 403), que no llegan al {@code @RestControllerAdvice}. Todo error lleva {@code type}, {@code title},
 * {@code status}, {@code detail}, {@code instance}, {@code code}, {@code requestId} y {@code timestamp}.
 */
@Component
@RequiredArgsConstructor
public class ProblemDetailFactory {

    public static final String MDC_REQUEST_ID = "requestId";
    private static final String TYPE_BASE = "https://prestalab/errors/";

    private final Clock clock;
    private final ObjectMapper objectMapper;

    public ProblemDetail create(HttpStatusCode status, ErrorCode code, String detail, String path,
            Map<String, ?> extensions) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setType(URI.create(TYPE_BASE + code.slug()));
        problem.setTitle(detail);
        problem.setInstance(toInstance(path));
        problem.setProperty("code", code.name());
        problem.setProperty("requestId", currentRequestId());
        problem.setProperty("timestamp", OffsetDateTime.now(clock));
        if (extensions != null) {
            extensions.forEach(problem::setProperty);
        }
        return problem;
    }

    public ProblemDetail of(HttpStatusCode status, ErrorCode code, String path, Object... args) {
        return create(status, code, code.message(args), path, null);
    }

    /** Escribe el problema como {@code application/problem+json} (para filtros y manejadores de seguridad). */
    public void write(HttpServletResponse response, ProblemDetail problem) throws IOException {
        response.setStatus(problem.getStatus());
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        objectMapper.writeValue(response.getOutputStream(), problem);
    }

    public void write(HttpServletRequest request, HttpServletResponse response, HttpStatusCode status,
            ErrorCode code) throws IOException {
        write(response, of(status, code, request.getRequestURI()));
    }

    public static String currentRequestId() {
        String id = MDC.get(MDC_REQUEST_ID);
        return id == null || id.isBlank() ? "n/a" : id;
    }

    private static URI toInstance(String path) {
        String clean = path == null ? "" : path;
        int query = clean.indexOf('?');
        if (query >= 0) {
            clean = clean.substring(0, query);
        }
        try {
            return UriComponentsBuilder.newInstance().path(clean).build().encode().toUri();
        } catch (RuntimeException ex) {
            return URI.create("/");
        }
    }
}
