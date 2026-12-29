package co.prestalab.shared.exception;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import lombok.Getter;

/**
 * Base de las excepciones de negocio (ADR 0001, 3.2). Fija el {@link ErrorCode}; el estado HTTP lo deriva
 * {@link GlobalExceptionHandler} de la subclase base, de modo que los servicios no conocen HTTP.
 * Se crean sin traza de pila: son flujo esperado y nunca envuelven una causa tecnica visible.
 */
@Getter
public abstract class BusinessException extends RuntimeException {

    private final transient ErrorCode code;
    private final transient Object[] args;
    private final transient Map<String, Object> properties = new LinkedHashMap<>();

    protected BusinessException(ErrorCode code, Object... args) {
        super(code.message(args), null, false, false);
        this.code = code;
        this.args = args == null ? new Object[0] : args.clone();
    }

    /** Anade una extension publica al {@code ProblemDetail} (por ejemplo {@code items}, {@code activeSession}). */
    public BusinessException with(String name, Object value) {
        properties.put(name, value);
        return this;
    }

    /** Extensiones publicas del {@code ProblemDetail}. */
    public Map<String, Object> getProperties() {
        return Collections.unmodifiableMap(properties);
    }
}
