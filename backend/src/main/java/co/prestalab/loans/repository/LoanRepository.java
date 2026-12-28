package co.prestalab.loans.repository;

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
}
