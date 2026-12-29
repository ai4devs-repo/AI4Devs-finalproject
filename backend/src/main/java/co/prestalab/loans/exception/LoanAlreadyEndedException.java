package co.prestalab.loans.exception;

import co.prestalab.shared.exception.ConflictException;
import co.prestalab.shared.exception.ErrorCode;

/** HTTP 409 {@code LOAN_ALREADY_ENDED} "La solicitud ya terminó": se intenta aprobar con la fecha fin anterior a hoy (RN-05a.8). */
public class LoanAlreadyEndedException extends ConflictException {

    public LoanAlreadyEndedException() {
        super(ErrorCode.LOAN_ALREADY_ENDED);
    }
}
