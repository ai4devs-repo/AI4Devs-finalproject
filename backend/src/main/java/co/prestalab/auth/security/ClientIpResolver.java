package co.prestalab.auth.security;

import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * Origen de conexion de la peticion. Detras de Vercel ({@code prestalab.auth.trust-forwarded-for=true}) es el primer
 * valor de {@code X-Forwarded-For}; en cualquier otro caso, la direccion remota (la cabecera se podria falsificar).
 */
@Component
@RequiredArgsConstructor
public class ClientIpResolver {

    static final String FORWARDED_FOR = "X-Forwarded-For";
    private static final String UNKNOWN = "unknown";

    private final AuthProperties properties;

    public String resolve(HttpServletRequest request) {
        if (properties.trustForwardedFor()) {
            String header = request.getHeader(FORWARDED_FOR);
            if (header != null && !header.isBlank()) {
                String first = header.split(",", 2)[0].trim();
                if (!first.isEmpty()) {
                    return first;
                }
            }
        }
        String remote = request.getRemoteAddr();
        return remote == null || remote.isBlank() ? UNKNOWN : remote;
    }
}
