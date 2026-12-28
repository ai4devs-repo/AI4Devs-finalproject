package co.prestalab.loans.repository;

import co.prestalab.loans.domain.ClosureReason;
import co.prestalab.loans.domain.LoanStatus;
import co.prestalab.loans.entity.Loan;
import jakarta.persistence.LockModeType;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * Prestamos. Sin {@code @SQLRestriction} en {@link Loan}: cada consulta filtra {@code deletedAt} de forma explicita
 * (ADR R-7). Prohibido invocar {@code delete*} (ArchitectureTest): ningun flujo borra prestamos (S-9).
 *
 * <p>Las consultas de negocio (bandejas, "Mis solicitudes", conteo en curso, retenidas y comprometidas) llegan con sus
 * historias (PLAB-57, PLAB-60, PLAB-67) y deben usar los indices de V4 descritos en la migracion: nunca una consulta
 * por prestamo para leer sus items o su historial (N+1), sino {@link LoanItemRepository} y
 * {@link LoanStatusHistoryRepository} con todos los ids de la pagina.
 */
public interface LoanRepository extends JpaRepository<Loan, Long> {

    /** Detalle de un prestamo vigente. */
    Optional<Loan> findByIdAndDeletedAtIsNull(Long id);

    /**
     * Bloquea la fila del prestamo ({@code SELECT ... FOR UPDATE} por llave primaria) antes de una transicion. Respeta
     * el orden de bloqueo users, loans, equipment (readme 3, "Disponibilidad y concurrencia", punto 6).
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select l from Loan l where l.id = :id and l.deletedAt is null")
    Optional<Loan> findActiveByIdForUpdate(@Param("id") Long id);

    /**
     * "Mis préstamos": los del titular, con filtro opcional por estado guardado. Orden y pagina los define el servicio
     * (lista blanca); el indice {@code idx_loans_student_status_start} resuelve el filtro por titular y estado.
     */
    @Query(value = """
            select l from Loan l
            where l.studentId = :studentId and l.deletedAt is null
              and (:status is null or l.status = :status)
            """,
            countQuery = """
            select count(l) from Loan l
            where l.studentId = :studentId and l.deletedAt is null
              and (:status is null or l.status = :status)
            """)
    Page<Loan> findMine(@Param("studentId") Long studentId, @Param("status") LoanStatus status, Pageable pageable);

    /**
     * Préstamos en curso del estudiante (RN-04.8; readme 3, "Lecturas que no dependen de las tareas programadas"): una
     * SOLICITADO cuenta mientras su inicio sea hoy o posterior, un APROBADO mientras su plazo de recogida esté vigente,
     * y ENTREGADO y VENCIDO siempre. El reloj llega como parámetro ({@code :today} y {@code :now} del {@code Clock}).
     */
    @Query(value = """
            SELECT COUNT(*) FROM loans l
            WHERE l.student_id = :studentId
              AND l.deleted_at IS NULL
              AND (   (l.status = 'SOLICITADO' AND l.start_date >= :today)
                   OR (l.status = 'APROBADO' AND l.pickup_deadline > :now)
                   OR  l.status IN ('ENTREGADO', 'VENCIDO'))
            """, nativeQuery = true)
    long countInProgress(@Param("studentId") Long studentId, @Param("today") LocalDate today,
            @Param("now") LocalDateTime now);

    /**
     * Préstamos del estudiante que ya vencieron sin devolverse (RN-SH03.5): VENCIDO, o ENTREGADO cuya fecha fin efectiva
     * ya pasó aunque la revisión de las 00:05 aún no lo haya marcado (A-12).
     */
    @Query(value = """
            SELECT COUNT(*) FROM loans l
            WHERE l.student_id = :studentId
              AND l.deleted_at IS NULL
              AND (l.status = 'VENCIDO' OR (l.status = 'ENTREGADO' AND l.effective_end_date < :today))
            """, nativeQuery = true)
    long countOverdueUnreturned(@Param("studentId") Long studentId, @Param("today") LocalDate today);

    /**
     * Bandeja del ENCARGADO o ADMIN: préstamos en un estado, con rango opcional sobre la fecha de inicio (extremos
     * incluidos). Las SOLICITADO con el inicio ya pasado no aparecen: ya no se pueden aprobar y la revisión de las
     * 00:05 las rechaza (A-12, readme 3), así que la lectura no depende de que la tarea haya corrido. Resuelve
     * {@code idx_loans_status_start (status, start_date)}.
     */
    @Query(value = """
            select l from Loan l
            where l.deletedAt is null and l.status = :status
              and (:from is null or l.startDate >= :from)
              and (:to is null or l.startDate <= :to)
              and (l.status <> co.prestalab.loans.domain.LoanStatus.SOLICITADO or l.startDate >= :today)
            """,
            countQuery = """
            select count(l) from Loan l
            where l.deletedAt is null and l.status = :status
              and (:from is null or l.startDate >= :from)
              and (:to is null or l.startDate <= :to)
              and (l.status <> co.prestalab.loans.domain.LoanStatus.SOLICITADO or l.startDate >= :today)
            """)
    Page<Loan> findInbox(@Param("status") LoanStatus status, @Param("from") LocalDate from, @Param("to") LocalDate to,
            @Param("today") LocalDate today, Pageable pageable);

    /**
     * {@code UPDATE ... WHERE status = :expected} de una transición (ADR D-6): escribe los hitos del préstamo solo si
     * sigue en el estado esperado y con la versión leída; devuelve las filas afectadas (0 = otra operación lo cambió).
     * Solo lo invoca {@code LoanTransitionService}. Incrementa {@code version} y fija {@code updatedAt} con el reloj de
     * la aplicación (A-3).
     */
    @Modifying
    @Query("""
            update Loan l set l.status = :#{#t.status}, l.approvedAt = :#{#t.approvedAt},
                l.approvedBy = :#{#t.approvedBy}, l.pickupDeadline = :#{#t.pickupDeadline},
                l.deliveredAt = :#{#t.deliveredAt}, l.deliveredBy = :#{#t.deliveredBy},
                l.returnedAt = :#{#t.returnedAt}, l.returnedBy = :#{#t.returnedBy},
                l.closedAt = :#{#t.closedAt}, l.closedBy = :#{#t.closedBy},
                l.closureReason = :#{#t.closureReason}, l.closureNote = :#{#t.closureNote},
                l.version = l.version + 1, l.updatedAt = :#{#t.updatedAt}
            where l.id = :#{#t.id} and l.status = :#{#t.expectedStatus} and l.version = :#{#t.expectedVersion}
              and l.deletedAt is null
            """)
    int applyTransition(@Param("t") TransitionValues t);

    /** Valores que escribe {@link #applyTransition}: los hitos del préstamo ya transicionado en memoria. */
    record TransitionValues(Long id, LoanStatus expectedStatus, long expectedVersion, LoanStatus status,
            LocalDateTime approvedAt, Long approvedBy, LocalDateTime pickupDeadline, LocalDateTime deliveredAt,
            Long deliveredBy, LocalDateTime returnedAt, Long returnedBy, LocalDateTime closedAt, Long closedBy,
            ClosureReason closureReason, String closureNote, LocalDateTime updatedAt) {

        /** Toma los hitos de {@code changed}, que ya aplicó su método de transición. */
        public static TransitionValues of(Loan changed, LoanStatus expectedStatus, LocalDateTime updatedAt) {
            return new TransitionValues(changed.getId(), expectedStatus, changed.getVersion(), changed.getStatus(),
                    changed.getApprovedAt(), changed.getApprovedBy(), changed.getPickupDeadline(),
                    changed.getDeliveredAt(), changed.getDeliveredBy(), changed.getReturnedAt(),
                    changed.getReturnedBy(), changed.getClosedAt(), changed.getClosedBy(), changed.getClosureReason(),
                    changed.getClosureNote(), updatedAt);
        }
    }
}
