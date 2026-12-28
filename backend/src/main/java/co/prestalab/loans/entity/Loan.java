package co.prestalab.loans.entity;

import co.prestalab.loans.domain.ClosureReason;
import co.prestalab.loans.domain.LoanStatus;
import co.prestalab.shared.entity.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.EnumSet;
import java.util.Objects;
import java.util.Set;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.Generated;
import org.hibernate.annotations.SQLDelete;
import org.hibernate.generator.EventType;

/**
 * Solicitud de prestamo de un estudiante y su ciclo de vida (tabla {@code loans}, migracion V4; HU-04, HU-05a a
 * HU-05e, SH-01 a SH-07).
 *
 * <p>Referencias a otros modulos solo por id (ADR D-3): {@code studentId} y los actores ({@code approvedBy},
 * {@code deliveredBy}, {@code returnedBy}, {@code closedBy}) son {@code users.id}; los equipos estan en
 * {@link LoanItem} por {@code equipment.id}. No hay {@code @OneToMany} hacia los items ni el historial: se leen en
 * bloque por {@code loan_id} con sus repositorios (sin N+1 ni relaciones bidireccionales).
 *
 * <p>Los metodos de transicion repiten las reglas de una sola fila de los {@code CHECK} ({@code chk_loans_*}) para
 * fallar antes de llegar a MySQL: estado de origen, actores, forma de la nota y orden de los hitos. Lo que depende de
 * "hoy", del horario de servicio o de otras filas (limite de 3, disponibilidad, plazo de recogida, quien puede actuar)
 * lo deciden los servicios y {@code LoanStateMachine} (PLAB-60) antes de llamar. Los instantes se truncan a segundos
 * porque la columna es {@code DATETIME} sin fracciones y MySQL redondearia (una entrega a las 9:59:59.6 quedaria en el
 * plazo de las 10:00 y violaria {@code chk_loans_timeline}).
 *
 * <p>Borrado logico sin {@code @SQLRestriction} (ADR R-7, Anexo C): ningun flujo borra prestamos (S-9) y los
 * repositorios filtran {@code deleted_at} de forma explicita. {@code @SQLDelete} es solo una red de seguridad contra el
 * borrado fisico y respeta el bloqueo optimista.
 */
@Entity
@Table(name = "loans")
@SQLDelete(sql = "UPDATE loans SET deleted_at = CURRENT_TIMESTAMP, version = version + 1 "
        + "WHERE id = ? AND version = ? AND deleted_at IS NULL")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Loan extends BaseEntity {

    /** Maximo de dias de un prestamo, ambos extremos incluidos (RN-04.2, {@code chk_loans_date_range}). */
    public static final int MAX_DAYS = 7;
    /** Maximo de prestamos en curso (SOLICITADO, APROBADO, ENTREGADO o VENCIDO) por estudiante (RN-04.8). */
    public static final int MAX_IN_PROGRESS = 3;
    public static final int CLOSURE_NOTE_MAX_LENGTH = 250;
    /** Minimo del motivo de un rechazo manual (RN-05a.2). */
    public static final int REJECTION_NOTE_MIN_LENGTH = 10;

    private static final Set<LoanStatus> DELIVERED = EnumSet.of(LoanStatus.ENTREGADO, LoanStatus.VENCIDO);

    @Column(name = "student_id", nullable = false, updatable = false)
    private Long studentId;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private LoanStatus status;

    @Column(name = "start_date", nullable = false, updatable = false)
    private LocalDate startDate;

    @Column(name = "end_date", nullable = false, updatable = false)
    private LocalDate endDate;

    @Column(name = "approved_at")
    private LocalDateTime approvedAt;

    @Column(name = "approved_by")
    private Long approvedBy;

    /** Plazo de recogida fijado al aprobar (PA-26); no cambia despues. */
    @Column(name = "pickup_deadline")
    private LocalDateTime pickupDeadline;

    @Column(name = "delivered_at")
    private LocalDateTime deliveredAt;

    @Column(name = "delivered_by")
    private Long deliveredBy;

    /**
     * Fecha fin efectiva (PA-25), columna generada por MySQL: {@code GREATEST(end_date, DATE(delivered_at))}, NULL
     * hasta la entrega. Nunca se escribe; Hibernate la vuelve a leer tras insertar o actualizar la fila.
     */
    @Generated(event = {EventType.INSERT, EventType.UPDATE})
    @Column(name = "effective_end_date", insertable = false, updatable = false)
    private LocalDate effectiveEndDate;

    @Column(name = "returned_at")
    private LocalDateTime returnedAt;

    @Column(name = "returned_by")
    private Long returnedBy;

    @Column(name = "closed_at")
    private LocalDateTime closedAt;

    /** Quien rechazo o cancelo; NULL cuando cerro el sistema (NO_RECOGIDO, SIN_RESOLVER_A_TIEMPO). */
    @Column(name = "closed_by")
    private Long closedBy;

    @Enumerated(EnumType.STRING)
    @Column(name = "closure_reason")
    private ClosureReason closureReason;

    @Column(name = "closure_note", length = CLOSURE_NOTE_MAX_LENGTH)
    private String closureNote;

    /** Bloqueo optimista de las transiciones, junto al UPDATE condicional por estado (ADR D-6). */
    @Version
    @Column(name = "version", nullable = false)
    private long version;

    private Loan(Long studentId, LocalDate startDate, LocalDate endDate) {
        this.studentId = Objects.requireNonNull(studentId, "studentId");
        this.startDate = Objects.requireNonNull(startDate, "startDate");
        this.endDate = Objects.requireNonNull(endDate, "endDate");
        if (endDate.isBefore(startDate)) {
            throw new IllegalArgumentException("endDate no puede ser anterior a startDate");
        }
        if (ChronoUnit.DAYS.between(startDate, endDate) >= MAX_DAYS) {
            throw new IllegalArgumentException("El rango maximo es de " + MAX_DAYS + " dias");
        }
        this.status = LoanStatus.SOLICITADO;
    }

    /**
     * Nueva solicitud en SOLICITADO (RN-04.5). "Inicio no anterior a hoy" lo valida el servicio con el {@code Clock};
     * los items se guardan aparte ({@link LoanItem}) en la misma transaccion.
     */
    public static Loan request(Long studentId, LocalDate startDate, LocalDate endDate) {
        return new Loan(studentId, startDate, endDate);
    }

    /** SOLICITADO a APROBADO (RN-05a.4). El plazo lo calcula {@code PickupDeadlinePolicy}. */
    public void approve(Long approverId, LocalDateTime at, LocalDateTime deadline) {
        requireStatus(LoanStatus.SOLICITADO);
        LocalDateTime approvedInstant = seconds(at);
        LocalDateTime deadlineInstant = seconds(deadline);
        if (approvedInstant.toLocalDate().isAfter(startDate)) {
            throw new IllegalStateException("No se aprueba una solicitud con el inicio pasado");
        }
        if (deadlineInstant.isBefore(approvedInstant) || deadlineInstant.toLocalDate().isBefore(startDate)) {
            throw new IllegalArgumentException("pickupDeadline debe ser posterior a la aprobacion y al inicio");
        }
        this.approvedBy = Objects.requireNonNull(approverId, "approverId");
        this.approvedAt = approvedInstant;
        this.pickupDeadline = deadlineInstant;
        this.status = LoanStatus.APROBADO;
    }

    /** APROBADO a ENTREGADO dentro del plazo de recogida y no antes del dia de inicio (RN-05b.2, RN-05b.3). */
    public void deliver(Long delivererId, LocalDateTime at) {
        requireStatus(LoanStatus.APROBADO);
        LocalDateTime instant = seconds(at);
        if (instant.isBefore(approvedAt) || !instant.isBefore(pickupDeadline)
                || instant.toLocalDate().isBefore(startDate)) {
            throw new IllegalStateException("La entrega esta fuera del plazo de recogida");
        }
        this.deliveredBy = Objects.requireNonNull(delivererId, "delivererId");
        this.deliveredAt = instant;
        this.status = LoanStatus.ENTREGADO;
    }

    /** ENTREGADO a VENCIDO (revision diaria; la condicion {@code effective_end_date < hoy} es del servicio). */
    public void markOverdue() {
        requireStatus(LoanStatus.ENTREGADO);
        this.status = LoanStatus.VENCIDO;
    }

    /** ENTREGADO o VENCIDO a DEVUELTO (RN-05c.5, PA-14). */
    public void registerReturn(Long receiverId, LocalDateTime at) {
        if (!DELIVERED.contains(status)) {
            throw new IllegalStateException("Solo se devuelve un prestamo ENTREGADO o VENCIDO, no " + status);
        }
        LocalDateTime instant = seconds(at);
        if (instant.isBefore(deliveredAt)) {
            throw new IllegalArgumentException("La devolucion no puede ser anterior a la entrega");
        }
        this.returnedBy = Objects.requireNonNull(receiverId, "receiverId");
        this.returnedAt = instant;
        this.status = LoanStatus.DEVUELTO;
    }

    /** Rechazo manual de una SOLICITADO con motivo de 10 a 250 caracteres (RN-05a.2), hasta el dia de inicio. */
    public void rejectManually(Long actorId, String note, LocalDateTime at) {
        close(ClosureReason.RECHAZO_MANUAL, actorId, note, at);
    }

    /** Rechazo de una SOLICITADO por la baja de uno de sus equipos, hasta el dia de inicio (RN-02b.3, S-7). */
    public void rejectForRetiredEquipment(Long actorId, LocalDateTime at) {
        close(ClosureReason.EQUIPO_DADO_DE_BAJA, actorId, null, at);
    }

    /** Cierre del sistema de una SOLICITADO desde el dia siguiente a su inicio (RN-05a.11). */
    public void closeUnresolved(LocalDateTime at) {
        close(ClosureReason.SIN_RESOLVER_A_TIEMPO, null, null, at);
    }

    /** Cierre del sistema de un APROBADO desde su plazo de recogida (RN-05e.1). */
    public void closeNotPickedUp(LocalDateTime at) {
        close(ClosureReason.NO_RECOGIDO, null, null, at);
    }

    /**
     * Cancelacion del titular (SH-07): una SOLICITADO hasta su dia de inicio o un APROBADO antes de su plazo. La nota
     * es opcional; en blanco se guarda NULL y se muestra "Cancelado por usuario".
     */
    public void cancel(Long studentActorId, String note, LocalDateTime at) {
        close(ClosureReason.CANCELACION_USUARIO, studentActorId, note, at);
    }

    private void close(ClosureReason reason, Long actorId, String note, LocalDateTime at) {
        LocalDateTime instant = seconds(at);
        boolean approved = status == LoanStatus.APROBADO;
        switch (reason) {
            case NO_RECOGIDO -> {
                requireStatus(LoanStatus.APROBADO);
                if (instant.isBefore(pickupDeadline)) {
                    throw new IllegalStateException("El plazo de recogida aun no vence");
                }
            }
            case SIN_RESOLVER_A_TIEMPO -> {
                requireStatus(LoanStatus.SOLICITADO);
                if (!instant.toLocalDate().isAfter(startDate)) {
                    throw new IllegalStateException("La solicitud aun puede resolverse");
                }
            }
            case RECHAZO_MANUAL, EQUIPO_DADO_DE_BAJA -> {
                requireStatus(LoanStatus.SOLICITADO);
                requireNotAfterStartDay(instant);
            }
            case CANCELACION_USUARIO -> {
                if (approved) {
                    if (!instant.isBefore(pickupDeadline)) {
                        throw new IllegalStateException("El plazo de recogida ya vencio");
                    }
                } else {
                    requireStatus(LoanStatus.SOLICITADO);
                    requireNotAfterStartDay(instant);
                }
            }
        }
        if (approved && instant.isBefore(approvedAt)) {
            throw new IllegalArgumentException("El cierre no puede ser anterior a la aprobacion");
        }
        if (reason.requiresActor()) {
            Objects.requireNonNull(actorId, "actorId");
        } else if (actorId != null) {
            throw new IllegalArgumentException(reason + " lo registra el sistema, sin actor");
        }
        this.closureNote = closureNote(reason, note);
        this.closureReason = reason;
        this.closedBy = actorId;
        this.closedAt = instant;
        this.status = reason.resultingStatus();
    }

    private static String closureNote(ClosureReason reason, String note) {
        String text = note == null || note.isBlank() ? null : note.strip();
        int length = text == null ? 0 : text.codePointCount(0, text.length());
        if (length > CLOSURE_NOTE_MAX_LENGTH) {
            throw new IllegalArgumentException("La nota supera " + CLOSURE_NOTE_MAX_LENGTH + " caracteres");
        }
        return switch (reason) {
            case RECHAZO_MANUAL -> {
                if (length < REJECTION_NOTE_MIN_LENGTH) {
                    throw new IllegalArgumentException("El motivo debe tener entre " + REJECTION_NOTE_MIN_LENGTH
                            + " y " + CLOSURE_NOTE_MAX_LENGTH + " caracteres");
                }
                yield text;
            }
            case CANCELACION_USUARIO -> text;
            default -> {
                if (text != null) {
                    throw new IllegalArgumentException(reason + " no lleva nota");
                }
                yield null;
            }
        };
    }

    private void requireNotAfterStartDay(LocalDateTime instant) {
        if (instant.toLocalDate().isAfter(startDate)) {
            throw new IllegalStateException("La solicitud ya paso su dia de inicio");
        }
    }

    private void requireStatus(LoanStatus expected) {
        if (status != expected) {
            throw new IllegalStateException("Se esperaba " + expected + " y el prestamo esta " + status);
        }
    }

    private static LocalDateTime seconds(LocalDateTime instant) {
        return Objects.requireNonNull(instant, "instant").truncatedTo(ChronoUnit.SECONDS);
    }
}
