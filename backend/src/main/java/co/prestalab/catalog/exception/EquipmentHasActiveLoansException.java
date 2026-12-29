package co.prestalab.catalog.exception;

import co.prestalab.shared.exception.ConflictException;
import co.prestalab.shared.exception.ErrorCode;

/** HTTP 409 {@code EQUIPMENT_HAS_ACTIVE_LOANS} "El equipo tiene préstamos activos" (RN-02b.2). */
public class EquipmentHasActiveLoansException extends ConflictException {

    public EquipmentHasActiveLoansException() {
        super(ErrorCode.EQUIPMENT_HAS_ACTIVE_LOANS);
    }
}
