package co.prestalab.loans.repository;

import co.prestalab.loans.entity.LoanItemReturn;
import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Lineas de devolucion de los items de los prestamos (solo insercion). Lectura en bloque por {@code loan_item_id}
 * ({@code uk_loan_item_returns_item_condition}, cuya primera columna es {@code loan_item_id}): una sola consulta para
 * el detalle de un prestamo o para toda una pagina, a partir de los ids que ya devolvio
 * {@link LoanItemRepository#findByLoanIdInAndDeletedAtIsNullOrderByLoanIdAscIdAsc}, sin N+1 y sin inicializar el
 * proxy de {@code LoanItem} (se agrupa por {@code LoanItemReturn#getLoanItemId()}).
 *
 * <p>El orden sale del propio indice, sin ordenar en memoria: MySQL ordena un {@code ENUM} por su posicion (BUENO,
 * CON_DESPERFECTOS, DANADO, PERDIDO) y el {@code id} va al final del indice secundario.
 */
public interface LoanItemReturnRepository extends JpaRepository<LoanItemReturn, Long> {

    List<LoanItemReturn> findByLoanItemIdInAndDeletedAtIsNullOrderByLoanItemIdAscConditionAscIdAsc(
            Collection<Long> loanItemIds);
}
