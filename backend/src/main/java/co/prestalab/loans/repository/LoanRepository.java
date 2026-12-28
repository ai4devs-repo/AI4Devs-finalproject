package co.prestalab.loans.repository;

import co.prestalab.loans.entity.Loan;
import jakarta.persistence.LockModeType;
import java.util.Optional;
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
}
