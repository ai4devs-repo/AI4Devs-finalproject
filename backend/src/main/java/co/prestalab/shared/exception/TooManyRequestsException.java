package co.prestalab.shared.exception;

import lombok.Getter;

/** HTTP 429. Lleva los segundos de espera, que el advice publica en la cabecera {@code Retry-After}. */
@Getter
public class TooManyRequestsException extends BusinessException {

    private final transient long retryAfterSeconds;

    public TooManyRequestsException(long retryAfterSeconds) {
        super(ErrorCode.TOO_MANY_ATTEMPTS);
        this.retryAfterSeconds = retryAfterSeconds;
    }
}
