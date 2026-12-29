package co.prestalab.catalog.exception;

import co.prestalab.shared.exception.ConflictException;
import co.prestalab.shared.exception.ErrorCode;

/** HTTP 409 {@code COMMITTED_UNITS} "Hay {n} unidades comprometidas" (RN-02a.6). */
public class CommittedUnitsException extends ConflictException {

    public CommittedUnitsException(int committedUnits) {
        super(ErrorCode.COMMITTED_UNITS, committedUnits);
    }
}
