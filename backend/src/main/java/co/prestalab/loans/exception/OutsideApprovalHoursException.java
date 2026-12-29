package co.prestalab.loans.exception;

import co.prestalab.shared.exception.ConflictException;
import co.prestalab.shared.exception.ErrorCode;

/** HTTP 409 {@code OUTSIDE_APPROVAL_HOURS}: las aprobaciones solo se hacen de 8:00 AM a 5:00 PM (RN-05a.10). */
public class OutsideApprovalHoursException extends ConflictException {

    public OutsideApprovalHoursException() {
        super(ErrorCode.OUTSIDE_APPROVAL_HOURS);
    }
}
