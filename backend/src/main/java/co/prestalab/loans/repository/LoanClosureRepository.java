package co.prestalab.loans.repository;

import co.prestalab.loans.entity.Loan;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/**
 * Candidatos a los cierres del sistema (PLAB-19 y PLAB-24). Solo ids, por lotes y avanzando por clave
 * ({@code id > :afterId}): un prestamo que siempre falla no puede repetirse en un bucle. El reloj llega como parametro
 * y cada cierre vuelve a comprobar la condicion con la fila bloqueada.
 */
public interface LoanClosureRepository extends Repository<Loan, Long> {

    /** SOLICITADO cuyo dia de inicio ya paso ({@code idx_loans_status_start}). */
    @Query("""
            select l.id from Loan l
            where l.deletedAt is null and l.status = co.prestalab.loans.domain.LoanStatus.SOLICITADO
              and l.startDate < :today and l.id > :afterId
            order by l.id
            """)
    List<Long> findUnresolvedIds(@Param("today") LocalDate today, @Param("afterId") Long afterId, Pageable page);

    /** APROBADO cuyo plazo de recogida ya vencio, limite inclusivo ({@code idx_loans_status_pickup}). */
    @Query("""
            select l.id from Loan l
            where l.deletedAt is null and l.status = co.prestalab.loans.domain.LoanStatus.APROBADO
              and l.pickupDeadline <= :now and l.id > :afterId
            order by l.id
            """)
    List<Long> findNotPickedUpIds(@Param("now") LocalDateTime now, @Param("afterId") Long afterId, Pageable page);
}
