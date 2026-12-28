package co.prestalab.auth.exception;

import co.prestalab.auth.domain.LoginFailureReason;
import co.prestalab.shared.exception.ErrorCode;
import co.prestalab.shared.exception.UnauthorizedException;
import lombok.Getter;

/**
 * 401 {@code INVALID_CREDENTIALS} "Credenciales inválidas", identico para contrasena incorrecta, correo inexistente
 * y cuenta dada de baja (RN-01b.2). El {@code reason} real es interno: solo se escribe en el log.
 */
public class InvalidCredentialsException extends UnauthorizedException {

    @Getter
    private final transient LoginFailureReason reason;

    public InvalidCredentialsException(LoginFailureReason reason) {
        super(ErrorCode.INVALID_CREDENTIALS);
        this.reason = reason;
    }
}
