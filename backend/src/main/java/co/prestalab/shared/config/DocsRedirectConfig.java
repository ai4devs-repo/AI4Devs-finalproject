package co.prestalab.shared.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.ViewControllerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Swagger UI en {@code /api/docs} (ADR 0001, 2.7). springdoc deriva la raiz de los recursos de la UI del
 * directorio de {@code springdoc.swagger-ui.path}: con {@code /api/docs/index.html} quedan bajo {@code /api/docs/},
 * que es lo unico que Vercel enruta al backend. Esta redireccion hace que {@code /api/docs} abra la UI.
 */
@Configuration
public class DocsRedirectConfig implements WebMvcConfigurer {

    @Override
    public void addViewControllers(ViewControllerRegistry registry) {
        registry.addRedirectViewController("/api/docs", "/api/docs/index.html");
    }
}
