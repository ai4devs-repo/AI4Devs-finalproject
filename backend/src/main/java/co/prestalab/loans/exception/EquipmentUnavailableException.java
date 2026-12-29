package co.prestalab.loans.exception;

import co.prestalab.shared.exception.ConflictException;
import co.prestalab.shared.exception.ErrorCode;

/** HTTP 409 {@code EQUIPMENT_UNAVAILABLE} "Equipo no disponible": en MANTENIMIENTO, dado de baja o inexistente (RN-04.6). */
public class EquipmentUnavailableException extends ConflictException {

    public EquipmentUnavailableException() {
        super(ErrorCode.EQUIPMENT_UNAVAILABLE);
    }
}
