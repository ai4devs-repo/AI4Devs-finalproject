package co.prestalab.loans;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import co.prestalab.loans.domain.LoanStatus;
import co.prestalab.loans.entity.Loan;
import co.prestalab.loans.repository.LoanRepository;
import co.prestalab.loans.service.LoanTransitionService;
import co.prestalab.shared.exception.ConcurrentModificationException;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * PLAB-67: el {@code UPDATE ... WHERE status = <esperado> AND version = <leida>} de {@code LoanTransitionService} contra
 * MySQL 8 real. Si otra operacion ya cambio el prestamo, no se escribe nada y se responde CONCURRENT_MODIFICATION.
 */
class LoanConditionalTransitionIT extends AbstractLoanIT {

    @Autowired
    private LoanRepository loans;
    @Autowired
    private LoanTransitionService transitions;
    @Autowired
    private TransactionTemplate tx;

    private long pendingLoan(long staff) throws Exception {
        long equipment = equipment("Condicional " + unique(), 3);
        return loan(student().id(), equipment, 1, "SOLICITADO", day(3), day(4), null);
    }

    /** Lee el prestamo y lo suelta de la sesion (como hace el servicio antes del UPDATE condicional) con la aprobacion aplicada. */
    private LoanRepository.TransitionValues approvedValues(long loanId, LoanStatus expected) {
        Loan loan = tx.execute(status -> loans.findByIdAndDeletedAtIsNull(loanId).orElseThrow());
        loan.approve(staffId(), NOW, day(3).atTime(10, 0));
        return LoanRepository.TransitionValues.of(loan, expected, NOW);
    }

    private int apply(LoanRepository.TransitionValues values) {
        return tx.execute(status -> loans.applyTransition(values));
    }

    @Test
    void theUpdateWritesTheMilestonesOnlyWhenTheStatusAndVersionMatch() throws Exception {
        long loanId = pendingLoan(0);

        int rows = apply(approvedValues(loanId, LoanStatus.SOLICITADO));

        assertThat(rows).isEqualTo(1);
        Map<String, Object> row = jdbc.queryForMap("SELECT status, approved_at, pickup_deadline, version, updated_at "
                + "FROM loans WHERE id = ?", loanId);
        assertThat(row.get("status")).isEqualTo("APROBADO");
        assertThat(row.get("approved_at")).isEqualTo(NOW);
        assertThat(row.get("pickup_deadline")).isEqualTo(day(3).atTime(10, 0));
        assertThat(((Number) row.get("version")).longValue()).isEqualTo(1L);
        assertThat(row.get("updated_at")).isEqualTo(NOW);
    }

    @Test
    void aDifferentExpectedStatusAffectsNoRow() throws Exception {
        long loanId = pendingLoan(0);

        int rows = apply(approvedValues(loanId, LoanStatus.APROBADO));

        assertThat(rows).isZero();
        assertThat(jdbc.queryForObject("SELECT status FROM loans WHERE id = ?", String.class, loanId))
                .isEqualTo("SOLICITADO");
    }

    @Test
    void aStaleVersionAffectsNoRow() throws Exception {
        long loanId = pendingLoan(0);
        LoanRepository.TransitionValues values = approvedValues(loanId, LoanStatus.SOLICITADO);
        jdbc.update("UPDATE loans SET version = version + 1 WHERE id = ?", loanId);

        assertThat(apply(values)).isZero();
        assertThat(jdbc.queryForObject("SELECT status FROM loans WHERE id = ?", String.class, loanId))
                .isEqualTo("SOLICITADO");
    }

    @Test
    void commitTransitionReportsAConcurrentModificationAndWritesNoHistory() throws Exception {
        long loanId = pendingLoan(0);
        long staff = staffId();

        assertThatThrownBy(() -> tx.executeWithoutResult(status -> {
            Loan loan = loans.findByIdAndDeletedAtIsNull(loanId).orElseThrow();
            loan.approve(staff, NOW, day(3).atTime(10, 0));
            // otra operacion (otra conexion, ya confirmada) cierra la solicitud entre la lectura y la escritura
            CompletableFuture.runAsync(() -> jdbc.update("UPDATE loans SET status = 'CANCELADO', "
                    + "closure_reason = 'CANCELACION_USUARIO', closed_by = student_id, closed_at = ? WHERE id = ?",
                    NOW, loanId)).join();
            transitions.commitTransition(loan, LoanStatus.SOLICITADO, staff, NOW);
        })).isInstanceOf(ConcurrentModificationException.class);

        assertThat(jdbc.queryForObject("SELECT status FROM loans WHERE id = ?", String.class, loanId))
                .isEqualTo("CANCELADO");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM loan_status_history WHERE loan_id = ?", Long.class, loanId))
                .isZero();
    }

    @Test
    void commitTransitionReturnsTheStoredLoanWithItsGeneratedColumns() throws Exception {
        long loanId = pendingLoan(0);
        long staff = staffId();

        Loan stored = tx.execute(status -> {
            Loan loan = loans.findByIdAndDeletedAtIsNull(loanId).orElseThrow();
            loan.approve(staff, NOW, day(3).atTime(10, 0));
            return transitions.commitTransition(loan, LoanStatus.SOLICITADO, staff, NOW);
        });

        assertThat(stored.getStatus()).isEqualTo(LoanStatus.APROBADO);
        assertThat(stored.getVersion()).isEqualTo(1L);
        assertThat(stored.getApprovedAt()).isEqualTo(NOW);
        assertThat(jdbc.queryForList("SELECT from_status, to_status, changed_by, changed_at FROM loan_status_history "
                + "WHERE loan_id = ?", loanId)).singleElement().satisfies(entry -> {
                    assertThat(entry.get("from_status")).isEqualTo("SOLICITADO");
                    assertThat(entry.get("to_status")).isEqualTo("APROBADO");
                    assertThat(entry.get("changed_by")).isEqualTo(staff);
                    assertThat((LocalDateTime) entry.get("changed_at")).isEqualTo(NOW);
                });
    }
}
