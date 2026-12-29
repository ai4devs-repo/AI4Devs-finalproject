package co.prestalab.loans.exception;

import co.prestalab.shared.exception.ConflictException;
import co.prestalab.shared.exception.ErrorCode;

/** HTTP 409 {@code OVERDUE_LOAN_PENDING}: el estudiante tiene un prestamo VENCIDO sin devolver (RN-SH03.5). */
public class OverdueLoanPendingException extends ConflictException {

    public OverdueLoanPendingException() {
        super(ErrorCode.OVERDUE_LOAN_PENDING);
    }
}
