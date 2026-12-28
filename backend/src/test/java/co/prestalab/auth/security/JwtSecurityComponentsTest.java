package co.prestalab.auth.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import co.prestalab.shared.security.AuthenticatedUser;
import co.prestalab.shared.security.Role;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException;

/** Emision y validacion del access token con el mismo Clock (A-2) y conversion de claims. */
class JwtSecurityComponentsTest {

    private static final ZoneId BOGOTA = ZoneId.of("America/Bogota");
    private static final AuthSecrets SECRETS = new AuthSecrets("unit-test-secret-with-at-least-32-bytes-ok", "");
    private static final AuthProperties PROPS = AuthProperties.of(
            new AuthProperties.RegisterRateLimit(10, Duration.ofMinutes(15)), false);
    private static final Instant T0 = Instant.parse("2026-11-03T15:00:00Z");

    private final JwtConfig config = new JwtConfig();

    private AccessTokenIssuer issuer(Clock clock) {
        return new AccessTokenIssuer(config.jwtEncoder(SECRETS), PROPS, clock);
    }

    private JwtDecoder decoder(Clock clock) {
        return config.jwtDecoder(SECRETS, PROPS, clock);
    }

    private static LocalDateTime local(Instant instant) {
        return LocalDateTime.ofInstant(instant, BOGOTA);
    }

    @Test
    void issuedTokenCarriesTheDocumentedClaimsAndFifteenMinutes() {
        Clock clock = Clock.fixed(T0, BOGOTA);

        AccessTokenIssuer.IssuedToken issued = issuer(clock).issue(7L, Role.ENCARGADO, 50L,
                local(T0).plusHours(8));
        Jwt jwt = decoder(clock).decode(issued.value());

        assertThat(jwt.getSubject()).isEqualTo("7");
        assertThat(jwt.getClaimAsString("role")).isEqualTo("ENCARGADO");
        assertThat(((Number) jwt.getClaim("sid")).longValue()).isEqualTo(50L);
        assertThat(jwt.getClaimAsString("iss")).isEqualTo("prestalab");
        assertThat(jwt.getIssuedAt()).isEqualTo(T0);
        assertThat(jwt.getExpiresAt()).isEqualTo(T0.plus(Duration.ofMinutes(15))).isEqualTo(issued.expiresAt());
    }

    @Test
    void expirationIsTrimmedToTheSessionMaxLifetime() {
        Clock clock = Clock.fixed(T0, BOGOTA);

        AccessTokenIssuer.IssuedToken issued = issuer(clock).issue(7L, Role.ESTUDIANTE, 50L,
                local(T0).plusMinutes(5));

        assertThat(issued.expiresAt()).isEqualTo(T0.plus(Duration.ofMinutes(5)));
    }

    @Test
    void decoderUsesTheSameClockSoAShiftedClockDoesNotMakeTokensLookExpired() {
        // Reloj de la aplicacion desplazado un mes al futuro (perfil e2e); el reloj del sistema no se usa.
        Clock shifted = Clock.fixed(T0.plus(Duration.ofDays(30)), BOGOTA);
        String token = issuer(shifted).issue(7L, Role.ESTUDIANTE, 50L, local(shifted.instant()).plusHours(1))
                .value();

        assertThat(decoder(shifted).decode(token).getSubject()).isEqualTo("7");
    }

    @Test
    void tokenIsRejectedAfterExpirationPlusTheThirtySecondSkew() {
        String token = issuer(Clock.fixed(T0, BOGOTA)).issue(7L, Role.ESTUDIANTE, 50L, local(T0).plusHours(1))
                .value();

        assertThat(decoder(Clock.fixed(T0.plus(Duration.ofMinutes(15)).plusSeconds(20), BOGOTA)).decode(token))
                .isNotNull();
        assertThatThrownBy(() -> decoder(Clock.fixed(T0.plus(Duration.ofMinutes(15)).plusSeconds(40), BOGOTA))
                .decode(token)).isInstanceOf(JwtException.class);
    }

    @Test
    void tokenSignedWithAnotherKeyOrIssuerIsRejected() {
        Clock clock = Clock.fixed(T0, BOGOTA);
        AuthSecrets other = new AuthSecrets("another-secret-with-at-least-32-bytes-long!", "");
        String forged = new AccessTokenIssuer(config.jwtEncoder(other), PROPS, clock)
                .issue(7L, Role.ADMIN, 50L, local(T0).plusHours(1)).value();

        assertThatThrownBy(() -> decoder(clock).decode(forged)).isInstanceOf(JwtException.class);
    }

    @Test
    void converterBuildsTheAuthenticatedUserWithTheRoleAuthority() {
        Clock clock = Clock.fixed(T0, BOGOTA);
        Jwt jwt = decoder(clock).decode(issuer(clock).issue(7L, Role.ADMIN, 50L, local(T0).plusHours(8)).value());

        SessionAuthenticationToken auth = (SessionAuthenticationToken) new SessionJwtConverter().convert(jwt);

        assertThat(auth.getPrincipal()).isEqualTo(new AuthenticatedUser(7L, Role.ADMIN));
        assertThat(auth.getSessionId()).isEqualTo(50L);
        assertThat(auth.isAuthenticated()).isTrue();
        assertThat(auth.getAuthorities()).extracting(Object::toString).containsExactly("ROLE_ADMIN");
        assertThat(auth.getCredentials()).isEqualTo(jwt.getTokenValue());
    }

    @Test
    void converterRejectsMissingOrInvalidClaims() {
        Jwt noSid = Jwt.withTokenValue("t").header("alg", "HS256").subject("7").claim("role", "ADMIN").build();
        Jwt badRole = Jwt.withTokenValue("t").header("alg", "HS256").subject("7").claim("role", "ROOT")
                .claim("sid", 1L).build();
        Jwt badSub = Jwt.withTokenValue("t").header("alg", "HS256").subject("abc").claim("role", "ADMIN")
                .claim("sid", 1L).build();
        SessionJwtConverter converter = new SessionJwtConverter();

        for (Jwt jwt : new Jwt[] {noSid, badRole, badSub}) {
            assertThatThrownBy(() -> converter.convert(jwt)).isInstanceOf(InvalidBearerTokenException.class);
        }
    }

    @Test
    void secretsRejectAKeyShorterThan256BitsAndNeverPrintThemselves() {
        assertThatThrownBy(() -> new AuthSecrets("corta", "")).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("32 bytes");
        assertThat(SECRETS.toString()).doesNotContain("unit-test-secret");
        assertThat(new BootstrapAdminProperties("a@b.c", "N", "$2a$hash").toString()).doesNotContain("hash");
    }

    @Test
    void propertiesRejectNonPositiveDurationsAndResolveTheLifetimePerRole() {
        AuthProperties.SessionMaxLifetime lifetime = PROPS.sessionMaxLifetime();

        assertThat(lifetime.forRole(Role.ESTUDIANTE)).isEqualTo(Duration.ofHours(1));
        assertThat(lifetime.forRole(Role.ENCARGADO)).isEqualTo(Duration.ofHours(8));
        assertThat(lifetime.forRole(Role.ADMIN)).isEqualTo(Duration.ofHours(8));
        assertThatThrownBy(() -> new AuthProperties.SessionMaxLifetime(Duration.ZERO, Duration.ofHours(8),
                Duration.ofHours(8))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new AuthProperties(PROPS.registerRateLimit(), false, Duration.ZERO,
                Duration.ofMinutes(30), Duration.ofSeconds(30), lifetime, true))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
