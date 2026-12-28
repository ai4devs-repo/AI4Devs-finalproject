package co.prestalab.loans.domain;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Rango efectivo de retencion de un prestamo (PA-28, convenciones de {@code historias-de-usuario.md}, RN-03.2): los
 * dias, ambos extremos incluidos, en que sus unidades no estan disponibles. Es la unica definicion de retencion:
 * la consulta SQL de unidades retenidas (readme, seccion 3) la repite para toda una pagina y las unidades comprometidas
 * la usan directamente, asi que ambas coinciden.
 *
 * <ul>
 *   <li>APROBADO con plazo vigente ({@code pickupDeadline > now}): de su inicio al dia en que vence el plazo de recogida
 *       o a su fecha fin, el que sea posterior. Con el plazo vencido ya no retiene, aunque el cierre automatico no haya
 *       corrido (A-12). Un prestamo de 1 dia aprobado a las 5:00 PM del dia 10 (plazo hasta las 10:00 AM del 11) retiene
 *       el 10 y el 11.</li>
 *   <li>ENTREGADO o VENCIDO: retiene hasta que se devuelve. Si su fecha fin no ha pasado cubre su rango; si ya paso
 *       (antes de hoy), cada dia desde hoy en adelante (rango abierto, {@link #isOpenEnded()}).</li>
 *   <li>SOLICITADO, RECHAZADO, CANCELADO y DEVUELTO no retienen.</li>
 * </ul>
 *
 * <p>Dominio puro: sin Spring ni JPA; la hora la recibe el llamador (siempre del {@code Clock}). {@code end} es
 * {@code null} en un rango abierto.
 */
public record RetentionRange(LocalDate start, LocalDate end) {

    /** Unidades de un prestamo junto a su rango, para calcular el maximo simultaneo. */
    public record Held(RetentionRange range, int units) {
        public Held {
            Objects.requireNonNull(range, "range");
            if (units < 1) {
                throw new IllegalArgumentException("units debe ser al menos 1");
            }
        }
    }

    public RetentionRange {
        Objects.requireNonNull(start, "start");
        if (end != null && end.isBefore(start)) {
            throw new IllegalArgumentException("end no puede ser anterior a start");
        }
    }

    /** Rango de un APROBADO: del inicio al posterior entre su fecha fin y el dia del plazo de recogida. */
    public static RetentionRange approved(LocalDate startDate, LocalDate endDate, LocalDateTime pickupDeadline) {
        Objects.requireNonNull(endDate, "endDate");
        Objects.requireNonNull(pickupDeadline, "pickupDeadline");
        LocalDate deadlineDay = pickupDeadline.toLocalDate();
        return new RetentionRange(startDate, deadlineDay.isAfter(endDate) ? deadlineDay : endDate);
    }

    /** Rango de un ENTREGADO o VENCIDO sin devolver: abierto si su fecha fin ya paso (anterior a {@code today}). */
    public static RetentionRange delivered(LocalDate startDate, LocalDate endDate, LocalDate today) {
        Objects.requireNonNull(endDate, "endDate");
        Objects.requireNonNull(today, "today");
        return new RetentionRange(startDate, endDate.isBefore(today) ? null : endDate);
    }

    /**
     * Rango de retencion de un prestamo segun su estado, o vacio si no retiene unidades. {@code now} es el instante
     * del reloj de la aplicacion; el dia de hoy sale de el.
     */
    public static Optional<RetentionRange> of(LoanStatus status, LocalDate startDate, LocalDate endDate,
            LocalDateTime pickupDeadline, LocalDateTime now) {
        Objects.requireNonNull(status, "status");
        Objects.requireNonNull(now, "now");
        return switch (status) {
            case APROBADO -> pickupDeadline != null && pickupDeadline.isAfter(now)
                    ? Optional.of(approved(startDate, endDate, pickupDeadline))
                    : Optional.empty();
            case ENTREGADO, VENCIDO -> Optional.of(delivered(startDate, endDate, now.toLocalDate()));
            case SOLICITADO, RECHAZADO, CANCELADO, DEVUELTO -> Optional.empty();
        };
    }

    /** Sin fecha de cierre: retiene cada dia desde su inicio hasta que se devuelva. */
    public boolean isOpenEnded() {
        return end == null;
    }

    /** Si retiene unidades el dia indicado. */
    public boolean contains(LocalDate day) {
        return !day.isBefore(start) && (end == null || !day.isAfter(end));
    }

    /** Si comparte al menos un dia con {@code [from, to]} (dos rangos se cruzan si comparten un dia). */
    public boolean overlaps(LocalDate from, LocalDate to) {
        if (to.isBefore(from)) {
            throw new IllegalArgumentException("to no puede ser anterior a from");
        }
        return !start.isAfter(to) && (end == null || !end.isBefore(from));
    }

    /**
     * Maximo de unidades retenidas en un mismo dia, entre todos los dias desde {@code today} en adelante (unidades
     * comprometidas, RN-02a.5). Los dias anteriores a hoy no cuentan. Sin retenciones es 0.
     */
    public static int peakUnits(Collection<Held> held, LocalDate today) {
        Objects.requireNonNull(today, "today");
        record Event(LocalDate day, int delta) {}
        List<Event> events = new ArrayList<>();
        for (Held item : held) {
            RetentionRange range = item.range();
            if (range.end() != null && range.end().isBefore(today)) {
                continue;
            }
            LocalDate from = range.start().isBefore(today) ? today : range.start();
            events.add(new Event(from, item.units()));
            if (range.end() != null) {
                events.add(new Event(range.end().plusDays(1), -item.units()));
            }
        }
        // En un mismo dia primero se restan las salidas: un rango que termina ayer no coincide con uno que empieza hoy.
        events.sort(Comparator.comparing(Event::day).thenComparingInt(Event::delta));
        int current = 0;
        int peak = 0;
        for (Event event : events) {
            current += event.delta();
            peak = Math.max(peak, current);
        }
        return peak;
    }
}
