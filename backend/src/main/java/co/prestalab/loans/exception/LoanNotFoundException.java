package co.prestalab.loans.exception;

import co.prestalab.shared.exception.ErrorCode;
import co.prestalab.shared.exception.ResourceNotFoundException;

/** HTTP 404 {@code LOAN_NOT_FOUND}: no existe o, para un ESTUDIANTE, es de otro titular (no se revela). */
public class LoanNotFoundException extends ResourceNotFoundException {

    public LoanNotFoundException() {
        super(ErrorCode.LOAN_NOT_FOUND);
    }
}
