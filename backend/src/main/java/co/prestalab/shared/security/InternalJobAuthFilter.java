package co.prestalab.shared.security;

import co.prestalab.shared.exception.ErrorCode;
import co.prestalab.shared.exception.ProblemDetailFactory;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.UrlPathHelper;

/**
 * Protege {@code /api/internal/**} con el secreto {@code CRON_SECRET} (Vercel lo envia como
 * {@code Authorization: Bearer <secreto>}). Comparacion en tiempo constante; si el secreto configurado esta vacio se
 * rechaza todo (denegado por defecto). Una peticion valida queda marcada con {@link #ATTR_AUTHORIZED}, que la regla
 * de {@code SecurityConfig} para {@code /api/internal/**} exige: sin la marca la ruta se deniega aunque el filtro no
 * la haya reconocido. Nunca registra el secreto; el rechazo lleva solo la IP remota.
 */
public class InternalJobAuthFilter extends OncePerRequestFilter {

    /** Atributo de la peticion que fija este filtro cuando el secreto es correcto. */
    public static final String ATTR_AUTHORIZED = "prestalab.internalJobAuthorized";

    private static final Logger log = LoggerFactory.getLogger(InternalJobAuthFilter.class);
    private static final String INTERNAL_ROOT = "/api/internal";
    private static final String BEARER = "Bearer ";

    private final byte[] expectedDigest;
    private final ProblemDetailFactory problems;
    private final UrlPathHelper pathHelper = new UrlPathHelper();

    public InternalJobAuthFilter(String cronSecret, ProblemDetailFactory problems) {
        this.expectedDigest = cronSecret == null || cronSecret.isBlank() ? null : sha256(cronSecret);
        this.problems = problems;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = pathHelper.getPathWithinApplication(request);
        return !(path.equals(INTERNAL_ROOT) || path.startsWith(INTERNAL_ROOT + "/"));
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        if (isAuthorized(request.getHeader("Authorization"))) {
            request.setAttribute(ATTR_AUTHORIZED, Boolean.TRUE);
            chain.doFilter(request, response);
            return;
        }
        log.warn("internal_job_unauthorized remoteAddr={} configured={}", request.getRemoteAddr(),
                expectedDigest != null);
        problems.write(request, response, HttpStatus.UNAUTHORIZED, ErrorCode.INVALID_CRON_SECRET);
    }

    private boolean isAuthorized(String header) {
        if (expectedDigest == null || header == null || !header.startsWith(BEARER)) {
            return false;
        }
        // Se comparan resumenes de igual longitud: ni el contenido ni el largo del secreto se filtran por el tiempo.
        return MessageDigest.isEqual(expectedDigest, sha256(header.substring(BEARER.length()).strip()));
    }

    private static byte[] sha256(String value) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 no disponible", e);
        }
    }
}
