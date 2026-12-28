package co.prestalab.loans.exception;

import co.prestalab.shared.exception.ConflictException;
import co.prestalab.shared.exception.ErrorCode;

/**
 * HTTP 409 {@code LOAN_ALREADY_STARTED} "La solicitud ya inició": se intenta aprobar con el inicio anterior a hoy y la
 * fecha fin todavía vigente (RN-05a.8).
 */
public class LoanAlreadyStartedException extends ConflictException {

    public LoanAlreadyStartedException() {
        super(ErrorCode.LOAN_ALREADY_STARTED);
    }
}
