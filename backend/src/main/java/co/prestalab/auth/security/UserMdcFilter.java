package co.prestalab.auth.security;

import co.prestalab.shared.web.RequestTraceFilter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.slf4j.MDC;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Pone {@code userId} y {@code role} en el MDC y como atributos de la peticion (Spring Security limpia el contexto
 * antes de que termine el filtro de traza). Se registra solo en la cadena de seguridad, tras el filtro del token
 * (no es un bean para que el contenedor de servlets no lo duplique).
 */
public class UserMdcFilter extends OncePerRequestFilter {

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication instanceof SessionAuthenticationToken token) {
            String userId = String.valueOf(token.getPrincipal().id());
            String role = token.getPrincipal().role().name();
            MDC.put(RequestTraceFilter.MDC_USER_ID, userId);
            MDC.put(RequestTraceFilter.MDC_ROLE, role);
            request.setAttribute(RequestTraceFilter.ATTR_USER_ID, userId);
            request.setAttribute(RequestTraceFilter.ATTR_ROLE, role);
        }
        chain.doFilter(request, response);
    }
}
