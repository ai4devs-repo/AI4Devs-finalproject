package co.prestalab.loans.repository;

import co.prestalab.loans.entity.LoanStatusHistory;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Historial de estados (solo insercion). La linea de tiempo de un prestamo sale ordenada de
 * {@code idx_loan_status_history_loan_changed (loan_id, changed_at)}; el {@code id} desempata transiciones con el
 * mismo instante.
 */
public interface LoanStatusHistoryRepository extends JpaRepository<LoanStatusHistory, Long> {

    List<LoanStatusHistory> findByLoanIdAndDeletedAtIsNullOrderByChangedAtAscIdAsc(Long loanId);
}
