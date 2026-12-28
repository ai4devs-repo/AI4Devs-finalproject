package co.prestalab.shared.web;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.UUID;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.HandlerMapping;

/**
 * Primer filtro de la cadena (ADR 0001, 2.1 y 2.3): fija el {@code X-Request-Id} (el del cliente si cumple
 * {@code ^[A-Za-z0-9-]{8,64}$}, si no un UUID), lo pone en el MDC y en la respuesta, y escribe una linea de acceso
 * por peticion. No lee cuerpos ni registra la cadena de consulta, tokens, correos o contrasenas.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class RequestTraceFilter extends OncePerRequestFilter {

    public static final String REQUEST_ID_HEADER = "X-Request-Id";
    public static final String EDGE_ID_HEADER = "x-vercel-id";
    public static final String MDC_REQUEST_ID = "requestId";
    public static final String MDC_EDGE_ID = "edgeId";
    public static final String MDC_USER_ID = "userId";
    public static final String MDC_ROLE = "role";
    /** Atributos de la peticion que rellena {@code UserMdcFilter} (Spring Security limpia el contexto antes del final). */
    public static final String ATTR_USER_ID = "prestalab.userId";
    public static final String ATTR_ROLE = "prestalab.role";

    private static final Pattern VALID_REQUEST_ID = Pattern.compile("^[A-Za-z0-9-]{8,64}$");
    private static final Pattern UNSAFE = Pattern.compile("[^\\x21-\\x7E]");
    private static final Logger ACCESS = LoggerFactory.getLogger("prestalab.access");

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        long start = System.nanoTime();
        String requestId = resolveRequestId(request.getHeader(REQUEST_ID_HEADER));
        String edgeId = clean(request.getHeader(EDGE_ID_HEADER));
        MDC.put(MDC_REQUEST_ID, requestId);
        if (edgeId != null) {
            MDC.put(MDC_EDGE_ID, edgeId);
        }
        response.setHeader(REQUEST_ID_HEADER, requestId);
        try {
            chain.doFilter(request, response);
        } finally {
            long durationMs = (System.nanoTime() - start) / 1_000_000;
            Object route = request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
            Object userId = request.getAttribute(ATTR_USER_ID);
            Object role = request.getAttribute(ATTR_ROLE);
            ACCESS.info("http_request method={} path={} route={} status={} durationMs={} userId={} role={} "
                            + "requestId={} edgeId={}",
                    request.getMethod(), clean(request.getRequestURI()), route == null ? "-" : route,
                    response.getStatus(), durationMs, userId == null ? "-" : userId, role == null ? "-" : role,
                    requestId, edgeId == null ? "-" : edgeId);
            MDC.remove(MDC_REQUEST_ID);
            MDC.remove(MDC_EDGE_ID);
            MDC.remove(MDC_USER_ID);
            MDC.remove(MDC_ROLE);
        }
    }

    static String resolveRequestId(String candidate) {
        if (candidate != null && VALID_REQUEST_ID.matcher(candidate).matches()) {
            return candidate;
        }
        return UUID.randomUUID().toString();
    }

    /** Evita inyeccion en el log: solo caracteres imprimibles y largo acotado. */
    private static String clean(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String safe = UNSAFE.matcher(value).replaceAll("?");
        return safe.length() > 200 ? safe.substring(0, 200) : safe;
    }
}
