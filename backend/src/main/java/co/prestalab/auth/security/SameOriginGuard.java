package co.prestalab.auth.security;

import co.prestalab.shared.config.PrestaLabProperties;
import co.prestalab.shared.exception.ErrorCode;
import co.prestalab.shared.exception.ForbiddenOperationException;
import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.util.List;
import java.util.Locale;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Proteccion CSRF de los dos endpoints que usan la cookie (ADR 2.6.1): ademas de {@code SameSite=Strict}, rechaza con
 * 403 {@code ACCESS_DENIED} toda peticion cuyo {@code Origin} (o {@code Sec-Fetch-Site}) no sea el propio sitio. Un
 * cliente sin esas cabeceras (no es un navegador) no esta expuesto a CSRF y pasa.
 */
@Component
public class SameOriginGuard {

    private static final Logger log = LoggerFactory.getLogger(SameOriginGuard.class);

    private final List<String> allowedOrigins;

    public SameOriginGuard(PrestaLabProperties properties) {
        this.allowedOrigins = properties.cors().allowedOrigins().stream()
                .map(String::trim).filter(origin -> !origin.isEmpty())
                .map(origin -> origin.toLowerCase(Locale.ROOT)).toList();
    }

    public void check(HttpServletRequest request) {
        String origin = request.getHeader("Origin");
        boolean allowed;
        if (origin != null) {
            allowed = isOwnHost(origin, request.getHeader("Host"))
                    || allowedOrigins.contains(origin.trim().toLowerCase(Locale.ROOT));
        } else {
            String fetchSite = request.getHeader("Sec-Fetch-Site");
            allowed = fetchSite == null || "same-origin".equals(fetchSite) || "none".equals(fetchSite);
        }
        if (!allowed) {
            log.warn("cross_origin_rejected path={}", request.getRequestURI());
            throw new ForbiddenOperationException(ErrorCode.ACCESS_DENIED);
        }
    }

    private static boolean isOwnHost(String origin, String host) {
        if (host == null) {
            return false;
        }
        try {
            URI uri = URI.create(origin.trim());
            if (uri.getHost() == null) {
                return false;
            }
            String authority = uri.getPort() < 0 ? uri.getHost() : uri.getHost() + ":" + uri.getPort();
            return authority.equalsIgnoreCase(host.trim());
        } catch (IllegalArgumentException ex) {
            return false;
        }
    }
}
