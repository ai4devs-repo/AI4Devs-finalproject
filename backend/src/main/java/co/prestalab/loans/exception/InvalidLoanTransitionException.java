package co.prestalab.loans.exception;

import co.prestalab.shared.exception.ConflictException;
import co.prestalab.shared.exception.ErrorCode;

/**
 * HTTP 409. La transicion pedida no existe en el diagrama de estados. El {@code code} depende del destino para que el
 * mensaje sea el de la historia: {@code LOAN_NOT_PENDING}, {@code LOAN_NOT_APPROVED}, {@code LOAN_NOT_DELIVERED},
 * {@code LOAN_ALREADY_DELIVERED} o {@code LOAN_NOT_CANCELLABLE}.
 */
public class InvalidLoanTransitionException extends ConflictException {

    public InvalidLoanTransitionException(ErrorCode code) {
        super(code);
    }
}
