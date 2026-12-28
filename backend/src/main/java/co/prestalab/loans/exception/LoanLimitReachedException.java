package co.prestalab.loans.exception;

import co.prestalab.shared.exception.ConflictException;
import co.prestalab.shared.exception.ErrorCode;

/** HTTP 409 {@code LOAN_LIMIT_REACHED} "Ya tienes 3 préstamos en curso" (RN-04.8). */
public class LoanLimitReachedException extends ConflictException {

    public LoanLimitReachedException() {
        super(ErrorCode.LOAN_LIMIT_REACHED);
    }
}
