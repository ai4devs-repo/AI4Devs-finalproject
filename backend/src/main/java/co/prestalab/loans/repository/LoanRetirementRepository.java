package co.prestalab.loans.repository;

import co.prestalab.loans.entity.LoanItem;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/**
 * Consultas de la baja de un equipo (HU-02b). Repositorio propio para no editar {@code LoanRepository}. Los
 * prestamos se leen por {@code loan_items.equipment_id} (indice {@code idx_loan_items_equipment_loan}).
 */
public interface LoanRetirementRepository extends Repository<LoanItem, Long> {

    /**
     * Bloquea las filas de {@code loans} (solo ellas) de las solicitudes SOLICITADO que incluyen el equipo y devuelve
     * sus ids ascendentes. Se ejecuta antes de bloquear el equipo (orden loans, equipment).
     */
    @Query(value = """
            SELECT l.id
            FROM loans l
            WHERE l.deleted_at IS NULL
              AND l.status = 'SOLICITADO'
              AND l.id IN (SELECT li.loan_id FROM loan_items li WHERE li.equipment_id = :equipmentId)
            ORDER BY l.id
            FOR UPDATE
            """, nativeQuery = true)
    List<Long> lockRequestedLoanIds(@Param("equipmentId") Long equipmentId);

    /** Ids de las solicitudes SOLICITADO vigentes que incluyen el equipo (sin bloquear). */
    @Query(value = """
            SELECT l.id
            FROM loans l
            WHERE l.deleted_at IS NULL
              AND l.status = 'SOLICITADO'
              AND l.id IN (SELECT li.loan_id FROM loan_items li WHERE li.equipment_id = :equipmentId)
            ORDER BY l.id
            """, nativeQuery = true)
    List<Long> requestedLoanIds(@Param("equipmentId") Long equipmentId);

    /**
     * Si existe un prestamo que impide la baja: APROBADO con plazo de recogida vigente (A-12), o ENTREGADO o VENCIDO.
     * El reloj llega como parametro.
     */
    @Query(value = """
            SELECT EXISTS (
                SELECT 1
                FROM loan_items li
                JOIN loans l ON l.id = li.loan_id
                WHERE li.equipment_id = :equipmentId
                  AND l.deleted_at IS NULL
                  AND (   (l.status = 'APROBADO' AND l.pickup_deadline > :now)
                       OR  l.status IN ('ENTREGADO', 'VENCIDO'))
            )
            """, nativeQuery = true)
    long existsActive(@Param("equipmentId") Long equipmentId, @Param("now") LocalDateTime now);
}
