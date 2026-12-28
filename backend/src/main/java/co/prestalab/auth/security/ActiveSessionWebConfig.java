package co.prestalab.auth.security;

import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/** Registra {@link ActiveSessionInterceptor} en {@code /api/**} excluyendo solo lo publico (ADR 2.6.3). */
@Configuration
@RequiredArgsConstructor
public class ActiveSessionWebConfig implements WebMvcConfigurer {

    private final ActiveSessionInterceptor interceptor;

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(interceptor).addPathPatterns("/api/**").excludePathPatterns(
                "/api/auth/register", "/api/auth/login", "/api/auth/refresh", "/api/auth/logout",
                "/api/actuator/health", "/api/actuator/health/**",
                "/api/docs", "/api/docs/**",
                "/api/internal/**");
    }
}
