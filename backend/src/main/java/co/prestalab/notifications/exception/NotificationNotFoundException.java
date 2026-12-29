package co.prestalab.notifications.exception;

import co.prestalab.shared.exception.ErrorCode;
import co.prestalab.shared.exception.ResourceNotFoundException;

/** HTTP 404 {@code NOTIFICATION_NOT_FOUND}: no existe o es de otro destinatario (no se revela). */
public class NotificationNotFoundException extends ResourceNotFoundException {

    public NotificationNotFoundException() {
        super(ErrorCode.NOTIFICATION_NOT_FOUND);
    }
}
