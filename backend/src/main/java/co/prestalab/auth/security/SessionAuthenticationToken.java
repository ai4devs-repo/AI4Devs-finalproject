package co.prestalab.auth.security;

import co.prestalab.shared.security.AuthenticatedUser;
import java.util.List;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;

/** Autenticacion de una peticion con access token valido: principal {@link AuthenticatedUser} y sesion ({@code sid}). */
public class SessionAuthenticationToken extends AbstractAuthenticationToken {

    private final transient AuthenticatedUser principal;
    private final long sessionId;
    private final transient Jwt jwt;

    public SessionAuthenticationToken(AuthenticatedUser principal, long sessionId, Jwt jwt) {
        super(List.of(new SimpleGrantedAuthority(principal.role().authority())));
        this.principal = principal;
        this.sessionId = sessionId;
        this.jwt = jwt;
        setAuthenticated(true);
    }

    @Override
    public AuthenticatedUser getPrincipal() {
        return principal;
    }

    @Override
    public Object getCredentials() {
        return jwt.getTokenValue();
    }

    public long getSessionId() {
        return sessionId;
    }
}
