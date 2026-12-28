package co.prestalab.shared.config;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.LocalTime;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/** Propiedades {@code prestalab.*} comunes (las de cada modulo, como {@code prestalab.auth.*}, van en el suyo). */
@Validated
@ConfigurationProperties(prefix = "prestalab")
public record PrestaLabProperties(
        @NotBlank @DefaultValue("America/Bogota") String timeZone,
        @NotNull @DefaultValue ServiceHours serviceHours,
        @NotNull @DefaultValue ClockSettings clock,
        @NotNull @DefaultValue Cors cors) {

    /** Horario de servicio y de aprobaciones (8:00 AM a 5:00 PM). */
    public record ServiceHours(@NotNull @DefaultValue("08:00") LocalTime start,
            @NotNull @DefaultValue("17:00") LocalTime end) {

        public ServiceHours {
            if (start != null && end != null && !end.isAfter(start)) {
                throw new IllegalArgumentException("prestalab.service-hours.end debe ser posterior a start");
            }
        }
    }

    /**
     * Reloj desplazado, solo con el perfil {@code e2e}. {@code startTime} es la hora local de hoy a la que arranca;
     * {@code fixedStart} (ISO-8601 con desplazamiento) la sustituye si se define.
     */
    public record ClockSettings(String fixedStart, @NotNull @DefaultValue("09:00") LocalTime startTime) {

        public boolean hasFixedStart() {
            return fixedStart != null && !fixedStart.isBlank();
        }
    }

    /** CORS: origenes permitidos (vacio = mismo origen). */
    public record Cors(@DefaultValue List<String> allowedOrigins) {}
}
