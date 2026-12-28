package co.prestalab.auth.security;

import co.prestalab.shared.security.AuthenticatedUser;
import co.prestalab.shared.security.Role;
import org.springframework.core.convert.converter.Converter;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException;
import org.springframework.stereotype.Component;

/** Convierte los claims {@code sub}, {@code role} y {@code sid} en el principal {@link AuthenticatedUser}. */
@Component
public class SessionJwtConverter implements Converter<Jwt, AbstractAuthenticationToken> {

    @Override
    public AbstractAuthenticationToken convert(Jwt jwt) {
        try {
            Long userId = Long.valueOf(jwt.getSubject());
            Role role = Role.valueOf(jwt.getClaimAsString("role"));
            Object sid = jwt.getClaim("sid");
            if (!(sid instanceof Number number)) {
                throw new IllegalArgumentException("sid ausente");
            }
            return new SessionAuthenticationToken(new AuthenticatedUser(userId, role), number.longValue(), jwt);
        } catch (RuntimeException ex) {
            throw new InvalidBearerTokenException("Token con claims inválidos");
        }
    }
}
