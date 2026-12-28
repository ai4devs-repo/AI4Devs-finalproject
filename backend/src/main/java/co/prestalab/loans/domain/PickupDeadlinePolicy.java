package co.prestalab.loans.domain;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.Objects;

/**
 * Plazo de recogida de un prestamo al aprobarse (convenciones de {@code historias-de-usuario.md}, PA-26, RN-05a.12).
 * Dominio puro: sin Spring ni JPA; la hora de aprobacion la recibe el llamador (siempre del {@code Clock}).
 *
 * <ul>
 *   <li>Regla general: 2 horas de servicio contadas desde la aprobacion. Si se aprueba antes del dia de inicio, cuentan
 *       desde la apertura del dia de inicio (plazo hasta las 10:00 AM). Lo que no cabe en el dia sigue desde la
 *       apertura del dia siguiente (aprobacion a las 4:00 PM: hasta las 9:00 AM del dia siguiente; a las 5:00 PM:
 *       hasta las 10:00 AM del dia siguiente).</li>
 *   <li>Excepcion de 1 dia (fecha fin igual a la de inicio): si se aprueba el propio dia de inicio despues de las
 *       3:00 PM (las 3:00 PM exactas no), el plazo llega hasta las 10:00 AM del dia siguiente. El plazo puede
 *       sobrepasar la fecha fin.</li>
 * </ul>
 */
public final class PickupDeadlinePolicy {

    /** Duracion del plazo, en tiempo de servicio. */
    public static final Duration PICKUP_WINDOW = Duration.ofHours(2);
    /** Pasada esta hora, un prestamo de 1 dia aprobado el dia de inicio tiene plazo hasta {@link #SHORT_LOAN_DEADLINE}. */
    public static final LocalTime SHORT_LOAN_CUTOFF = LocalTime.of(15, 0);
    /** Hora del dia siguiente hasta la que llega el plazo en la excepcion de 1 dia. */
    public static final LocalTime SHORT_LOAN_DEADLINE = LocalTime.of(10, 0);

    private final ServiceCalendar calendar;

    public PickupDeadlinePolicy(ServiceCalendar calendar) {
        this.calendar = Objects.requireNonNull(calendar, "calendar");
    }

    public ServiceCalendar calendar() {
        return calendar;
    }

    /**
     * Plazo de recogida de un prestamo aprobado en {@code approvedAt}.
     *
     * @throws IllegalArgumentException la aprobacion es posterior al dia de inicio (no se aprueba, RN-05a.8) o las
     *     fechas son incoherentes
     */
    public LocalDateTime deadline(LocalDate startDate, LocalDate endDate, LocalDateTime approvedAt) {
        Objects.requireNonNull(startDate, "startDate");
        Objects.requireNonNull(endDate, "endDate");
        Objects.requireNonNull(approvedAt, "approvedAt");
        if (endDate.isBefore(startDate)) {
            throw new IllegalArgumentException("endDate no puede ser anterior a startDate");
        }
        LocalDate approvalDay = approvedAt.toLocalDate();
        if (approvalDay.isAfter(startDate)) {
            throw new IllegalArgumentException("No se aprueba una solicitud cuyo inicio ya paso");
        }
        boolean oneDay = startDate.equals(endDate);
        if (oneDay && approvalDay.equals(startDate) && approvedAt.toLocalTime().isAfter(SHORT_LOAN_CUTOFF)) {
            return startDate.plusDays(1).atTime(SHORT_LOAN_DEADLINE);
        }
        LocalDateTime countFrom = approvalDay.isBefore(startDate) ? startDate.atTime(calendar.start()) : approvedAt;
        return calendar.addServiceTime(countFrom, PICKUP_WINDOW);
    }

    /**
     * Rango efectivo de retencion que tendria la solicitud si se aprobara en {@code approvedAt}: desde su inicio hasta el
     * dia en que vence su plazo o su fecha fin, el que sea posterior (PA-28).
     */
    public RetentionRange retentionIfApproved(LocalDate startDate, LocalDate endDate, LocalDateTime approvedAt) {
        return RetentionRange.approved(startDate, endDate, deadline(startDate, endDate, approvedAt));
    }
}
