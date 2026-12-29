package co.prestalab.loans.repository;

import co.prestalab.loans.entity.LoanItem;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/**
 * Prestamos APROBADO que una devolucion con unidades DANADO o PERDIDO puede dejar sin cobertura (PLAB-22, RN-05d.4).
 * Solo lectura y por lote. Lee {@code loan_items} desde {@code idx_loan_items_equipment_loan (equipment_id, loan_id,
 * quantity)} (cubriente) y une {@code loans} por llave primaria. El reloj llega como parametro, nunca {@code NOW()}.
 */
public interface AffectedLoanRepository extends Repository<LoanItem, Long> {

    /** Unidades que un prestamo APROBADO vigente pide de un equipo. */
    interface ApprovedRequestRow {
        Long getLoanId();

        Long getEquipmentId();

        Integer getQuantity();
    }

    /**
     * Lineas de prestamos APROBADO cuyo plazo de recogida sigue vigente ({@code pickup_deadline > :now}; uno vencido ya
     * no retiene ni cuenta, A-12) y que piden alguno de los equipos dados. El llamador compara cada linea contra el
     * nuevo total del equipo (C-4: cada prestamo por separado, sin sumar con otros).
     */
    @Query(value = """
            SELECT li.loan_id AS loanId, li.equipment_id AS equipmentId, li.quantity AS quantity
            FROM loan_items li
            JOIN loans l ON l.id = li.loan_id
            WHERE li.equipment_id IN (:equipmentIds)
              AND l.deleted_at IS NULL
              AND l.status = 'APROBADO'
              AND l.pickup_deadline > :now
            ORDER BY li.loan_id, li.equipment_id
            """, nativeQuery = true)
    List<ApprovedRequestRow> findApprovedRequests(@Param("equipmentIds") Collection<Long> equipmentIds,
            @Param("now") LocalDateTime now);
}
