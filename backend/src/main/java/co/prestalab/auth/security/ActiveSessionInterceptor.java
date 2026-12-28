package co.prestalab.auth.security;

import co.prestalab.auth.service.SessionValidationService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * Unico punto de control de cuenta y sesion (ADR 2.6.3): en toda peticion autenticada, de cualquier rol y tambien las
 * lecturas, comprueba que la cuenta siga activa y la sesion vigente. Corta de inmediato tras una baja, un cierre
 * administrativo, un desplazamiento o un cierre de sesion. Se registra para {@code /api/**} menos lo publico (ver
 * {@link ActiveSessionWebConfig}). Es un interceptor y no un filtro para que el {@code GlobalExceptionHandler}
 * resuelva el 401 con el mismo formato que el resto. Las peticiones anonimas ya las rechazo la cadena de seguridad.
 */
@Component
@RequiredArgsConstructor
public class ActiveSessionInterceptor implements HandlerInterceptor {

    private final SessionValidationService sessions;

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        // Unica autenticacion posible en produccion: el access token del resource server.
        if (authentication instanceof SessionAuthenticationToken token) {
            sessions.requireActiveSession(token.getSessionId(), token.getPrincipal().id());
        }
        return true;
    }
}
