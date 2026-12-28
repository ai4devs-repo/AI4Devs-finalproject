package co.prestalab.loans.exception;

import co.prestalab.shared.exception.ConflictException;
import co.prestalab.shared.exception.ErrorCode;
import java.util.List;

/**
 * HTTP 409 {@code INSUFFICIENT_UNITS} "Unidades insuficientes" con {@code items[]} {@code {equipmentId, name,
 * requested, available}} por cada equipo que no alcanza (RN-04.3, RN-04.4).
 */
public class InsufficientUnitsException extends ConflictException {

    /** Un equipo sin unidades suficientes en el rango pedido. */
    public record Shortage(Long equipmentId, String name, int requested, int available) {}

    public InsufficientUnitsException(List<Shortage> shortages) {
        super(ErrorCode.INSUFFICIENT_UNITS);
        with("items", List.copyOf(shortages));
    }
}
