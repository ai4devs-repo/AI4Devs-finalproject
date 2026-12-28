package co.prestalab.shared.exception;

/** HTTP 409 {@code CONCURRENT_MODIFICATION}: bloqueo optimista, espera de bloqueo agotada o interbloqueo. */
public class ConcurrentModificationException extends ConflictException {

    public ConcurrentModificationException() {
        super(ErrorCode.CONCURRENT_MODIFICATION);
    }
}
