package co.prestalab.loans.exception;

import co.prestalab.shared.exception.ConflictException;
import co.prestalab.shared.exception.ErrorCode;

/** HTTP 409 {@code LOAN_NOT_STARTED} "El préstamo aún no inicia": se intenta entregar antes del día de inicio (RN-05b.3). */
public class LoanNotStartedException extends ConflictException {

    public LoanNotStartedException() {
        super(ErrorCode.LOAN_NOT_STARTED);
    }
}
