package co.prestalab.shared.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Activa {@code @Scheduled} (tareas locales y de contenedor siempre encendido). Se desactiva con
 * {@code prestalab.jobs.scheduling-enabled=false}: en pruebas de integracion y E2E, que crean a proposito prestamos con
 * plazo vencido que la tarea cerraria.
 */
@Configuration
@EnableScheduling
@ConditionalOnProperty(prefix = "prestalab.jobs", name = "scheduling-enabled", havingValue = "true",
        matchIfMissing = true)
public class SchedulingConfig {}
