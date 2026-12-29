package co.prestalab.loans.repository;

import co.prestalab.loans.entity.LoanItem;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/**
 * Consultas de unidades retenidas y comprometidas (PLAB-57, HU-03 y HU-02a). Solo lectura y siempre por lote, nunca
 * una consulta por equipo.
 *
 * <p>Ambas leen {@code loan_items} solo desde {@code idx_loan_items_equipment_loan (equipment_id, loan_id, quantity)}
 * (cubriente: por eso no se filtra {@code loan_items.deleted_at}, que ningun flujo escribe) y unen {@code loans} por
 * llave primaria. El reloj llega siempre como parametro ({@code :now} del {@code Clock} y {@code :today = DATE(:now)}):
 * nunca {@code NOW()} ni {@code CURDATE()}, para que el reloj desplazado del perfil e2e y las pruebas funcionen.
 *
 * <p>La condicion de cada estado es la de {@code RetentionRange}: un APROBADO retiene mientras su plazo de recogida no
 * vence ({@code pickup_deadline > :now}, A-12) hasta el posterior entre su fecha fin y el dia del plazo; un ENTREGADO o
 * VENCIDO retiene hasta devolverse, y con la fecha fin ya pasada cubre cada dia desde hoy.
 */
public interface LoanRetentionRepository extends Repository<LoanItem, Long> {

    /** Unidades retenidas de un equipo en un rango, ya sumadas. */
    interface RetainedRow {
        Long getEquipmentId();

        Long getRetained();
    }

    /** Un prestamo que retiene unidades de un equipo, con lo necesario para construir su {@code RetentionRange}. */
    interface HeldRow {
        Long getEquipmentId();

        Integer getQuantity();

        String getStatus();

        LocalDate getStartDate();

        LocalDate getEndDate();

        LocalDateTime getPickupDeadline();
    }

    /**
     * Unidades retenidas por equipo en {@code [start, end]} (readme 3, "Disponibilidad y concurrencia"). Los equipos sin
     * retenciones no aparecen en el resultado.
     */
    @Query(value = """
            SELECT li.equipment_id AS equipmentId, CAST(SUM(li.quantity) AS SIGNED) AS retained
            FROM loan_items li
            JOIN loans l ON l.id = li.loan_id
            WHERE li.equipment_id IN (:equipmentIds)
              AND l.deleted_at IS NULL
              AND l.start_date <= :end
              AND (   (l.status = 'APROBADO'
                       AND l.pickup_deadline > :now
                       AND GREATEST(l.end_date, DATE(l.pickup_deadline)) >= :start)
                   OR (l.status IN ('ENTREGADO', 'VENCIDO')
                       AND (l.end_date >= :start OR l.end_date < :today)))
            GROUP BY li.equipment_id
            """, nativeQuery = true)
    List<RetainedRow> retainedUnits(@Param("equipmentIds") Collection<Long> equipmentIds,
            @Param("start") LocalDate start, @Param("end") LocalDate end, @Param("now") LocalDateTime now,
            @Param("today") LocalDate today);

    /**
     * Prestamos que retienen unidades de los equipos dados desde hoy en adelante (unidades comprometidas, RN-02a.5):
     * los APROBADO con plazo vigente cuyo rango efectivo no termino antes de hoy y todos los ENTREGADO y VENCIDO. El
     * maximo simultaneo lo calcula {@code RetentionRange.peakUnits}.
     */
    @Query(value = """
            SELECT li.equipment_id AS equipmentId, li.quantity AS quantity, l.status AS status,
                   l.start_date AS startDate, l.end_date AS endDate, l.pickup_deadline AS pickupDeadline
            FROM loan_items li
            JOIN loans l ON l.id = li.loan_id
            WHERE li.equipment_id IN (:equipmentIds)
              AND l.deleted_at IS NULL
              AND (   (l.status = 'APROBADO'
                       AND l.pickup_deadline > :now
                       AND GREATEST(l.end_date, DATE(l.pickup_deadline)) >= :today)
                   OR  l.status IN ('ENTREGADO', 'VENCIDO'))
            """, nativeQuery = true)
    List<HeldRow> heldFromToday(@Param("equipmentIds") Collection<Long> equipmentIds, @Param("now") LocalDateTime now,
            @Param("today") LocalDate today);
}
