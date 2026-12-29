package co.prestalab.loans.exception;

import co.prestalab.shared.exception.ConflictException;
import co.prestalab.shared.exception.ErrorCode;

/**
 * HTTP 409 {@code SERVICE_NOT_STARTED} "El servicio inicia a las 8:00 AM": se intenta entregar fuera del horario de
 * servicio (RN-05b.3). Antes de las 8:00 AM es el texto de la historia; de 5:01 PM a 7:59 AM dentro del plazo es el
 * texto provisional de P-E2-4 (pendiente del product-owner).
 */
public class ServiceNotStartedException extends ConflictException {

    public ServiceNotStartedException() {
        super(ErrorCode.SERVICE_NOT_STARTED);
    }
}
