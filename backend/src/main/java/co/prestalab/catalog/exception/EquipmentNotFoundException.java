package co.prestalab.catalog.exception;

import co.prestalab.shared.exception.ErrorCode;
import co.prestalab.shared.exception.ResourceNotFoundException;

/** HTTP 404 {@code EQUIPMENT_NOT_FOUND}: no existe o esta dado de baja. */
public class EquipmentNotFoundException extends ResourceNotFoundException {

    public EquipmentNotFoundException() {
        super(ErrorCode.EQUIPMENT_NOT_FOUND);
    }
}
