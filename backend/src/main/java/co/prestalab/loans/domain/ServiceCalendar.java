package co.prestalab.loans.domain;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.Objects;

/**
 * Horario de servicio (convenciones de {@code historias-de-usuario.md}): de {@code start} a {@code end}, ambas horas
 * incluidas (8:00 AM a 5:00 PM por defecto). Las aprobaciones solo ocurren dentro del horario (RN-05a.10) y el plazo de
 * recogida se cuenta en horas de servicio. Dominio puro: sin Spring ni JPA, la hora la recibe el llamador.
 */
public record ServiceCalendar(LocalTime start, LocalTime end) {

    /** 8:00 AM a 5:00 PM. */
    public static final ServiceCalendar DEFAULT = new ServiceCalendar(LocalTime.of(8, 0), LocalTime.of(17, 0));

    public ServiceCalendar {
        Objects.requireNonNull(start, "start");
        Objects.requireNonNull(end, "end");
        if (!end.isAfter(start)) {
            throw new IllegalArgumentException("end debe ser posterior a start");
        }
    }

    /** Si la hora cae en el horario, con ambos extremos incluidos (las 5:00 PM exactas si, las 5:00:01 PM no). */
    public boolean isWithinServiceHours(LocalTime time) {
        Objects.requireNonNull(time, "time");
        return !time.isBefore(start) && !time.isAfter(end);
    }

    /**
     * Instante en que se cumplen {@code amount} de tiempo de servicio contados desde {@code from}. Lo que cae fuera del
     * horario no cuenta: un instante anterior a la apertura cuenta desde la apertura, uno posterior al cierre desde la
     * apertura del dia siguiente, y lo que no cabe en el dia sigue desde la apertura del dia siguiente (desde las
     * 4:00 PM, 2 horas llegan a las 9:00 AM del dia siguiente).
     */
    public LocalDateTime addServiceTime(LocalDateTime from, Duration amount) {
        Objects.requireNonNull(from, "from");
        Objects.requireNonNull(amount, "amount");
        if (amount.isNegative()) {
            throw new IllegalArgumentException("amount no puede ser negativo");
        }
        LocalDateTime cursor = from;
        if (cursor.toLocalTime().isBefore(start)) {
            cursor = cursor.toLocalDate().atTime(start);
        } else if (cursor.toLocalTime().isAfter(end)) {
            cursor = cursor.toLocalDate().plusDays(1).atTime(start);
        }
        Duration remaining = amount;
        while (true) {
            Duration availableToday = Duration.between(cursor, cursor.toLocalDate().atTime(end));
            if (remaining.compareTo(availableToday) <= 0) {
                return cursor.plus(remaining);
            }
            remaining = remaining.minus(availableToday);
            cursor = cursor.toLocalDate().plusDays(1).atTime(start);
        }
    }
}
