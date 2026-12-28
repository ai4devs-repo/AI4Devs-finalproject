package co.prestalab.loans.entity;

import co.prestalab.shared.entity.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.util.Objects;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.SQLDelete;

/**
 * Equipo y cantidad de una solicitud (tabla {@code loan_items}, migracion V4; RN-04.1). Un equipo aparece una sola vez
 * por solicitud ({@code uk_loan_items_loan_equipment}) y los items no cambian despues de crearla (RN-SH07.6).
 *
 * <p>Relacion unidireccional LAZY hacia {@link Loan} dentro del modulo; el equipo es de {@code catalog} y se
 * referencia solo por id (ADR D-3): su nombre y codigo se leen de {@code equipment} con
 * {@code EquipmentCatalogService.findSummaries(ids)} en una sola llamada por pagina, sin copiarlos (3FN, R-7).
 * {@link #getLoanId()} sale de una columna de solo lectura, asi que agrupar items por prestamo no inicializa proxies.
 */
@Entity
@Table(name = "loan_items")
@SQLDelete(sql = "UPDATE loan_items SET deleted_at = CURRENT_TIMESTAMP WHERE id = ? AND deleted_at IS NULL")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class LoanItem extends BaseEntity {

    /** Cantidad minima por equipo (RN-04.1, {@code chk_loan_items_quantity}). */
    public static final int MIN_QUANTITY = 1;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "loan_id", nullable = false, updatable = false)
    private Loan loan;

    /** Misma columna que {@link #loan}, de solo lectura: da el id sin inicializar el proxy del prestamo. */
    @Column(name = "loan_id", insertable = false, updatable = false)
    private Long loanId;

    @Column(name = "equipment_id", nullable = false, updatable = false)
    private Long equipmentId;

    @Column(name = "quantity", nullable = false, updatable = false)
    private int quantity;

    private LoanItem(Loan loan, Long equipmentId, int quantity) {
        if (quantity < MIN_QUANTITY) {
            throw new IllegalArgumentException("quantity debe ser al menos " + MIN_QUANTITY);
        }
        this.loan = Objects.requireNonNull(loan, "loan");
        this.loanId = loan.getId();
        this.equipmentId = Objects.requireNonNull(equipmentId, "equipmentId");
        this.quantity = quantity;
    }

    /** Item de una solicitud. El prestamo se guarda antes (id IDENTITY) en la misma transaccion. */
    public static LoanItem of(Loan loan, Long equipmentId, int quantity) {
        return new LoanItem(loan, equipmentId, quantity);
    }
}
