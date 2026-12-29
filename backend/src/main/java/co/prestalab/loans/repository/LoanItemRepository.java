package co.prestalab.loans.repository;

import co.prestalab.loans.entity.LoanItem;
import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Items de los prestamos. Lectura en bloque por {@code loan_id} ({@code uk_loan_items_loan_equipment}, cuya primera
 * columna es {@code loan_id}): una sola consulta para el detalle o para toda una pagina de prestamos, sin N+1 y sin
 * inicializar el proxy de {@code Loan} (se agrupa por {@code LoanItem#getLoanId()}).
 */
public interface LoanItemRepository extends JpaRepository<LoanItem, Long> {

    List<LoanItem> findByLoanIdInAndDeletedAtIsNullOrderByLoanIdAscIdAsc(Collection<Long> loanIds);
}
