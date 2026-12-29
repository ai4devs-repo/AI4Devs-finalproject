package co.prestalab.loans.entity;

import co.prestalab.loans.domain.ReturnCondition;
import co.prestalab.shared.entity.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.util.Objects;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.SQLDelete;

/**
 * Resultado de la devolucion de un item por estado (tabla {@code loan_item_returns}, migracion V5; HU-05c, HU-05d):
 * cuantas unidades de un equipo del prestamo vuelven en cada estado y con que observacion. Una fila por estado con al
 * menos una unidad ({@code uk_loan_item_returns_item_condition}).
 *
 * <p>Solo insercion ({@code @Immutable}): la escribe el servicio de devolucion en la misma transaccion que pasa el
 * prestamo a DEVUELTO; esa transaccion valida tambien que la suma de las filas de cada item iguale
 * {@link LoanItem#getQuantity()} (RN-05c.2), porque un {@code CHECK} no puede sumar filas. Las invariantes de una sola
 * fila son las mismas que los {@code CHECK} de V5 para fallar antes de llegar a MySQL.
 *
 * <p>Relacion unidireccional LAZY hacia {@link LoanItem} dentro del modulo (sin coleccion inversa en
 * {@code LoanItem}). {@link #getLoanItemId()} sale de una columna de solo lectura, asi que agrupar devoluciones por
 * item no inicializa proxies. Como el resto de entidades no lleva {@code @SQLRestriction} (ADR 0001, R-7, RO-6): los
 * repositorios filtran {@code deleted_at} de forma explicita.
 */
@Entity
@Immutable
@Table(name = "loan_item_returns")
@SQLDelete(sql = "UPDATE loan_item_returns SET deleted_at = CURRENT_TIMESTAMP WHERE id = ? AND deleted_at IS NULL")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class LoanItemReturn extends BaseEntity {

    /** Unidades minimas por fila (RN-05c.2, {@code chk_loan_item_returns_quantity}). */
    public static final int MIN_QUANTITY = 1;

    /** Longitud maxima de la observacion (supuesto S-5, {@code VARCHAR(500)}). */
    public static final int NOTES_MAX_LENGTH = 500;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "loan_item_id", nullable = false, updatable = false)
    private LoanItem loanItem;

    /** Misma columna que {@link #loanItem}, de solo lectura: da el id sin inicializar el proxy del item. */
    @Column(name = "loan_item_id", insertable = false, updatable = false)
    private Long loanItemId;

    @Enumerated(EnumType.STRING)
    @Column(name = "item_condition", nullable = false, updatable = false)
    private ReturnCondition condition;

    @Column(name = "quantity", nullable = false, updatable = false)
    private int quantity;

    @Column(name = "notes", length = NOTES_MAX_LENGTH, updatable = false)
    private String notes;

    private LoanItemReturn(LoanItem loanItem, ReturnCondition condition, int quantity, String notes) {
        if (quantity < MIN_QUANTITY) {
            throw new IllegalArgumentException("quantity debe ser al menos " + MIN_QUANTITY);
        }
        this.condition = Objects.requireNonNull(condition, "condition");
        String text = notes == null || notes.isBlank() ? null : notes.strip();
        if (text == null && condition.requiresNotes()) {
            throw new IllegalArgumentException("La observacion es obligatoria para " + condition);
        }
        if (text != null && text.codePointCount(0, text.length()) > NOTES_MAX_LENGTH) {
            throw new IllegalArgumentException("La observacion supera " + NOTES_MAX_LENGTH + " caracteres");
        }
        this.loanItem = Objects.requireNonNull(loanItem, "loanItem");
        this.loanItemId = loanItem.getId();
        this.quantity = quantity;
        this.notes = text;
    }

    /**
     * Linea de devolucion de un item ya guardado. La observacion se guarda recortada; en blanco equivale a sin
     * observacion, que solo se admite en {@link ReturnCondition#BUENO}.
     */
    public static LoanItemReturn of(LoanItem loanItem, ReturnCondition condition, int quantity, String notes) {
        return new LoanItemReturn(loanItem, condition, quantity, notes);
    }
}
