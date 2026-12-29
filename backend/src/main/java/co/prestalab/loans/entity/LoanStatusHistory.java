package co.prestalab.loans.entity;

import co.prestalab.loans.domain.LoanStatus;
import co.prestalab.shared.entity.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.SQLDelete;

/**
 * Bitacora de solo insercion de las transiciones de un prestamo (tabla {@code loan_status_history}, migracion V4; ADR
 * D-6). La escribe unicamente {@code LoanTransitionService} en la misma transaccion que cambia {@code loans.status}.
 *
 * <p>{@code @Immutable}: Hibernate nunca emite UPDATE sobre estas filas. El prestamo se referencia por id (no se
 * navega desde la bitacora) y el actor es {@code users.id} (D-3), NULL cuando actua el sistema. Que la transicion sea
 * valida lo exige {@code chk_loan_status_history_transition}; {@code changedAt} es el instante de negocio del
 * {@code Clock} (el mismo que {@code approved_at}, {@code delivered_at}, etc.), mientras que {@code createdAt} es el
 * instante tecnico de la insercion.
 */
@Entity
@Immutable
@Table(name = "loan_status_history")
@SQLDelete(sql = "UPDATE loan_status_history SET deleted_at = CURRENT_TIMESTAMP WHERE id = ? AND deleted_at IS NULL")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class LoanStatusHistory extends BaseEntity {

    @Column(name = "loan_id", nullable = false, updatable = false)
    private Long loanId;

    /** Estado anterior; NULL solo en la fila de creacion (NULL a SOLICITADO). */
    @Enumerated(EnumType.STRING)
    @Column(name = "from_status", updatable = false)
    private LoanStatus fromStatus;

    @Enumerated(EnumType.STRING)
    @Column(name = "to_status", nullable = false, updatable = false)
    private LoanStatus toStatus;

    @Column(name = "changed_by", updatable = false)
    private Long changedBy;

    @Column(name = "changed_at", nullable = false, updatable = false)
    private LocalDateTime changedAt;

    private LoanStatusHistory(Long loanId, LoanStatus fromStatus, LoanStatus toStatus, Long changedBy,
            LocalDateTime changedAt) {
        this.loanId = Objects.requireNonNull(loanId, "loanId");
        this.fromStatus = fromStatus;
        this.toStatus = Objects.requireNonNull(toStatus, "toStatus");
        this.changedBy = changedBy;
        this.changedAt = Objects.requireNonNull(changedAt, "changedAt").truncatedTo(ChronoUnit.SECONDS);
    }

    /**
     * Registra una transicion de un prestamo ya guardado. {@code changedBy} NULL = sistema (revision de las 00:05,
     * cierre de no recogidos). La validez de la transicion la decide {@code LoanStateMachine} antes de llamar.
     */
    public static LoanStatusHistory record(Loan loan, LoanStatus fromStatus, LoanStatus toStatus, Long changedBy,
            LocalDateTime changedAt) {
        Objects.requireNonNull(loan, "loan");
        return new LoanStatusHistory(loan.getId(), fromStatus, toStatus, changedBy, changedAt);
    }
}
