package co.prestalab.auth.security;

import co.prestalab.shared.security.Role;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import lombok.RequiredArgsConstructor;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Component;

/** Emite el access token: {@code sub}, {@code role}, {@code sid}, {@code iss}, {@code iat} y {@code exp}. */
@Component
@RequiredArgsConstructor
public class AccessTokenIssuer {

    private final JwtEncoder encoder;
    private final AuthProperties properties;
    private final Clock clock;

    /** Token firmado y su vencimiento. */
    public record IssuedToken(String value, Instant expiresAt) {}

    /** {@code exp = MIN(ahora + 15 min, sessionExpiresAt)}. {@code sessionExpiresAt} esta en la zona del reloj. */
    public IssuedToken issue(Long userId, Role role, Long sessionId, LocalDateTime sessionExpiresAt) {
        Instant now = clock.instant();
        Instant sessionEnd = sessionExpiresAt.atZone(clock.getZone()).toInstant();
        Instant ttlEnd = now.plus(properties.accessTokenTtl());
        Instant expiresAt = ttlEnd.isBefore(sessionEnd) ? ttlEnd : sessionEnd;
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(JwtConfig.ISSUER)
                .subject(String.valueOf(userId))
                .issuedAt(now)
                .expiresAt(expiresAt)
                .claim("role", role.name())
                .claim("sid", sessionId)
                .build();
        String token = encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims))
                .getTokenValue();
        return new IssuedToken(token, expiresAt);
    }
}
