package co.prestalab.auth.security;

import co.prestalab.shared.config.PrestaLabProperties;
import co.prestalab.shared.exception.ProblemDetailFactory;
import co.prestalab.shared.security.InternalJobAuthFilter;
import co.prestalab.shared.security.ProblemDetailAccessDeniedHandler;
import co.prestalab.shared.security.ProblemDetailAuthenticationEntryPoint;
import java.util.List;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.server.resource.web.BearerTokenResolver;
import org.springframework.security.oauth2.server.resource.web.DefaultBearerTokenResolver;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

/**
 * Seguridad (ADR 2.6.1): sin estado, CSRF desactivado (el access token viaja en la cabecera {@code Authorization}) y
 * errores 401/403 en {@code ProblemDetail}. Resource server JWT (HS256, validador con el mismo {@code Clock}); deja
 * abiertos la documentacion, la salud y los cuatro endpoints publicos de autenticacion; todo lo demas exige
 * autenticacion y, por metodo, el rol de {@code @PreAuthorize}. {@code /api/internal/**} no usa JWT: lo protege
 * {@link InternalJobAuthFilter} con {@code CRON_SECRET}. La comprobacion de cuenta y sesion por peticion la
 * hace {@link ActiveSessionInterceptor}.
 */
@Configuration
@EnableMethodSecurity
@RequiredArgsConstructor
public class SecurityConfig {

    private final ProblemDetailAuthenticationEntryPoint entryPoint;
    private final ProblemDetailAccessDeniedHandler accessDeniedHandler;
    private final PrestaLabProperties properties;
    private final JwtDecoder jwtDecoder;
    private final SessionJwtConverter jwtConverter;
    private final ProblemDetailFactory problems;

    /** Rutas publicas: nunca se evalua en ellas un access token (uno vencido no debe impedir iniciar o renovar). */
    private static final Set<String> PUBLIC_EXACT = Set.of("/api/auth/register", "/api/auth/login",
            "/api/auth/refresh", "/api/auth/logout", "/api/docs");
    private static final List<String> PUBLIC_PREFIXES = List.of("/api/docs/", "/api/actuator/health",
            "/api/internal/");

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http
                .csrf(AbstractHttpConfigurer::disable)
                .cors(Customizer.withDefaults())
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .exceptionHandling(handling -> handling
                        .authenticationEntryPoint(entryPoint)
                        .accessDeniedHandler(accessDeniedHandler))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/api/docs", "/api/docs/**").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/actuator/health", "/api/actuator/health/**").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/auth/register", "/api/auth/login",
                                "/api/auth/refresh", "/api/auth/logout").permitAll()
                        // Tareas internas: solo con el secreto CRON_SECRET (nunca permitAll ni un token de usuario).
                        // El filtro marca la peticion; sin la marca, aunque lo eluda una ruta distinta, se deniega.
                        .requestMatchers("/api/internal/**").access((authentication, context) ->
                                new AuthorizationDecision(Boolean.TRUE.equals(
                                        context.getRequest().getAttribute(InternalJobAuthFilter.ATTR_AUTHORIZED))))
                        .anyRequest().authenticated())
                .oauth2ResourceServer(resource -> resource
                        .bearerTokenResolver(bearerTokenResolver())
                        .jwt(jwt -> jwt.decoder(jwtDecoder).jwtAuthenticationConverter(jwtConverter))
                        .authenticationEntryPoint(entryPoint)
                        .accessDeniedHandler(accessDeniedHandler))
                .addFilterBefore(new InternalJobAuthFilter(properties.jobs().cronSecret(), problems),
                        BearerTokenAuthenticationFilter.class)
                .addFilterAfter(new UserMdcFilter(), BearerTokenAuthenticationFilter.class);
        return http.build();
    }

    BearerTokenResolver bearerTokenResolver() {
        DefaultBearerTokenResolver delegate = new DefaultBearerTokenResolver();
        return request -> isPublic(request.getRequestURI()) ? null : delegate.resolve(request);
    }

    private static boolean isPublic(String path) {
        return PUBLIC_EXACT.contains(path) || PUBLIC_PREFIXES.stream().anyMatch(path::startsWith);
    }

    /** Contrasenas con BCrypt (ADR 2.6.1). */
    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    /** CORS restringido a {@code CORS_ALLOWED_ORIGINS}; vacio en produccion (mismo origen). */
    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        List<String> origins = properties.cors().allowedOrigins().stream()
                .map(String::trim).filter(origin -> !origin.isEmpty()).toList();
        if (!origins.isEmpty()) {
            CorsConfiguration cors = new CorsConfiguration();
            cors.setAllowedOrigins(origins);
            cors.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
            cors.setAllowedHeaders(List.of("Authorization", "Content-Type", "X-Request-Id"));
            cors.setExposedHeaders(List.of("X-Request-Id", "Location", "Retry-After"));
            cors.setAllowCredentials(true);
            cors.setMaxAge(1800L);
            source.registerCorsConfiguration("/api/**", cors);
        }
        return source;
    }
}
