package co.prestalab.catalog.exception;

import co.prestalab.shared.exception.ConflictException;
import co.prestalab.shared.exception.ErrorCode;

/** HTTP 409 {@code INVENTORY_CODE_EXISTS} (RN-02a.2). Incluye los codigos de equipos dados de baja. */
public class InventoryCodeExistsException extends ConflictException {

    public InventoryCodeExistsException() {
        super(ErrorCode.INVENTORY_CODE_EXISTS);
    }
}
