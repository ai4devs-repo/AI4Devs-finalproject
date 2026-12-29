package co.prestalab.auth.security;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtIssuerValidator;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

/**
 * Access token JWT HS256 (ADR 2.6.1). Firma y valida con la clave {@code JWT_SECRET}. El validador de fechas usa el
 * <b>mismo {@link Clock}</b> que el emisor (A-2): con el reloj desplazado del perfil e2e, un token recien emitido no
 * parecera vencido ni futuro.
 */
@Configuration
public class JwtConfig {

    public static final String ISSUER = "prestalab";

    @Bean
    public JwtEncoder jwtEncoder(AuthSecrets secrets) {
        return new NimbusJwtEncoder(new ImmutableSecret<>(secretKey(secrets)));
    }

    @Bean
    public JwtDecoder jwtDecoder(AuthSecrets secrets, AuthProperties properties, Clock clock) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withSecretKey(secretKey(secrets))
                .macAlgorithm(MacAlgorithm.HS256).build();
        JwtTimestampValidator timestamps = new JwtTimestampValidator(properties.clockSkew());
        timestamps.setClock(clock);
        OAuth2TokenValidator<Jwt> validator =
                new DelegatingOAuth2TokenValidator<>(timestamps, new JwtIssuerValidator(ISSUER));
        decoder.setJwtValidator(validator);
        return decoder;
    }

    private static SecretKey secretKey(AuthSecrets secrets) {
        return new SecretKeySpec(secrets.jwtSecret().getBytes(StandardCharsets.UTF_8), "HmacSHA256");
    }
}
