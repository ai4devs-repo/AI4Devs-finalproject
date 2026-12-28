package co.prestalab.shared.config;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;

/**
 * Reloj unico de la aplicacion (ADR 0001, D-14 y A-2 del plan tecnico). Todo el codigo (servicios, auditoria JPA,
 * validador del JWT) obtiene la hora de este bean; las pruebas lo sustituyen por {@code Clock.fixed(...)}.
 *
 * <p>Con el perfil {@code e2e} el reloj arranca desplazado (por defecto, hoy a las 09:00 en la zona de la
 * institucion) y avanza desde ahi. El perfil {@code e2e} esta prohibido junto a {@code prod}, y la propiedad
 * {@code prestalab.clock.fixed-start} solo se admite con {@code e2e}: en ambos casos el arranque falla.
 */
@Configuration
public class ClockConfig {

    private static final Logger log = LoggerFactory.getLogger(ClockConfig.class);

    @Bean
    public ZoneId institutionZone(PrestaLabProperties properties) {
        return ZoneId.of(properties.timeZone());
    }

    @Bean
    public Clock clock(ZoneId institutionZone, PrestaLabProperties properties, Environment environment) {
        boolean e2e = environment.acceptsProfiles(Profiles.of("e2e"));
        boolean prod = environment.acceptsProfiles(Profiles.of("prod"));
        Clock clock = build(Clock.system(institutionZone), properties.clock(), e2e, prod);
        if (e2e) {
            log.warn("Reloj desplazado activo (perfil e2e): hora actual de la aplicacion {}", clock.instant());
        }
        return clock;
    }

    /** Logica pura de construccion, separada para probarla con un reloj base fijo. */
    static Clock build(Clock system, PrestaLabProperties.ClockSettings settings, boolean e2e, boolean prod) {
        if (e2e && prod) {
            throw new IllegalStateException(
                    "El perfil e2e (reloj desplazado) esta prohibido junto al perfil prod: revisa SPRING_PROFILES_ACTIVE");
        }
        if (!e2e) {
            if (settings.hasFixedStart()) {
                throw new IllegalStateException(
                        "prestalab.clock.fixed-start solo se admite con el perfil e2e");
            }
            return system;
        }
        Instant target = settings.hasFixedStart()
                ? OffsetDateTime.parse(settings.fixedStart().trim()).toInstant()
                : LocalDate.now(system).atTime(settings.startTime()).atZone(system.getZone()).toInstant();
        return Clock.offset(system, Duration.between(system.instant(), target));
    }
}
