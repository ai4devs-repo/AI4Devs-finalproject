package co.prestalab.shared.exception;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.validation.FieldError;
import org.springframework.validation.ObjectError;
import org.springframework.validation.method.ParameterErrors;
import org.springframework.validation.method.ParameterValidationResult;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/**
 * Traduce toda excepcion a {@code ProblemDetail} (ADR 0001, 2.2). Extiende {@link ResponseEntityExceptionHandler}
 * para que las excepciones estandar de Spring MVC tengan el mismo formato. Nunca expone texto de Jackson, de MySQL
 * ni trazas de pila; el detalle tecnico va solo al log.
 */
@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
@RequiredArgsConstructor
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    private final ProblemDetailFactory problems;

    // ---------- Negocio ----------

    @ExceptionHandler(BusinessException.class)
    ResponseEntity<Object> handleBusiness(BusinessException ex, HttpServletRequest request) {
        HttpStatus status = statusOf(ex);
        log.warn("business_error code={} status={} path={}", ex.getCode(), status.value(), request.getRequestURI());
        ProblemDetail problem = problems.create(status, ex.getCode(), ex.getMessage(), request.getRequestURI(),
                ex.getProperties());
        HttpHeaders headers = new HttpHeaders();
        if (ex instanceof TooManyRequestsException tooMany) {
            headers.set(HttpHeaders.RETRY_AFTER, Long.toString(tooMany.getRetryAfterSeconds()));
        }
        return respond(status, headers, problem);
    }

    static HttpStatus statusOf(BusinessException ex) {
        if (ex instanceof BadRequestException) {
            return HttpStatus.BAD_REQUEST;
        } else if (ex instanceof UnauthorizedException) {
            return HttpStatus.UNAUTHORIZED;
        } else if (ex instanceof ForbiddenOperationException) {
            return HttpStatus.FORBIDDEN;
        } else if (ex instanceof ResourceNotFoundException) {
            return HttpStatus.NOT_FOUND;
        } else if (ex instanceof TooManyRequestsException) {
            return HttpStatus.TOO_MANY_REQUESTS;
        } else if (ex instanceof ConflictException) {
            return HttpStatus.CONFLICT;
        }
        return HttpStatus.INTERNAL_SERVER_ERROR;
    }

    // ---------- Seguridad ----------

    @ExceptionHandler(AccessDeniedException.class)
    ResponseEntity<Object> handleAccessDenied(AccessDeniedException ex, HttpServletRequest request) {
        log.info("access_denied path={}", request.getRequestURI());
        return respond(HttpStatus.FORBIDDEN, new HttpHeaders(),
                problems.of(HttpStatus.FORBIDDEN, ErrorCode.ACCESS_DENIED, request.getRequestURI()));
    }

    // ---------- Validacion ----------

    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(MethodArgumentNotValidException ex,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        List<FieldErrorDetail> errors = new ArrayList<>();
        for (ObjectError error : ex.getBindingResult().getAllErrors()) {
            String field = error instanceof FieldError fieldError ? fieldError.getField() : error.getObjectName();
            errors.add(new FieldErrorDetail(field, messageOf(error)));
        }
        return validationResponse(errors, headers, request);
    }

    /** Texto de un campo con valor no convertible (enum o numero mal escrito en la consulta). */
    static final String INVALID_VALUE_MESSAGE = "El valor no es válido";

    /** Un fallo de conversion nunca expone el texto del framework (tipos y clases internas). */
    private static String messageOf(ObjectError error) {
        return error instanceof FieldError fieldError && fieldError.isBindingFailure()
                ? INVALID_VALUE_MESSAGE : error.getDefaultMessage();
    }

    @Override
    protected ResponseEntity<Object> handleHandlerMethodValidationException(HandlerMethodValidationException ex,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        List<FieldErrorDetail> errors = new ArrayList<>();
        for (ParameterValidationResult result : ex.getParameterValidationResults()) {
            if (result instanceof ParameterErrors parameterErrors) {
                for (FieldError fieldError : parameterErrors.getFieldErrors()) {
                    errors.add(new FieldErrorDetail(fieldError.getField(), fieldError.getDefaultMessage()));
                }
                for (ObjectError globalError : parameterErrors.getGlobalErrors()) {
                    errors.add(new FieldErrorDetail(globalError.getObjectName(), globalError.getDefaultMessage()));
                }
            } else {
                String name = result.getMethodParameter().getParameterName();
                result.getResolvableErrors().forEach(error ->
                        errors.add(new FieldErrorDetail(name == null ? "parameter" : name, error.getDefaultMessage())));
            }
        }
        return validationResponse(errors, headers, request);
    }

    @ExceptionHandler(ConstraintViolationException.class)
    ResponseEntity<Object> handleConstraintViolation(ConstraintViolationException ex, HttpServletRequest request) {
        List<FieldErrorDetail> errors = new ArrayList<>();
        for (ConstraintViolation<?> violation : ex.getConstraintViolations()) {
            errors.add(new FieldErrorDetail(fieldOf(violation.getPropertyPath()), violation.getMessage()));
        }
        return validationResponse(errors, new HttpHeaders(), new ServletWebRequest(request));
    }

    /** Ruta del campo sin el nombre del metodo: {@code search.from -> from}. */
    private static String fieldOf(Path path) {
        StringBuilder field = new StringBuilder();
        boolean first = true;
        for (Path.Node node : path) {
            if (first) {
                first = false;
                continue;
            }
            if (node.getName() != null) {
                if (!field.isEmpty()) {
                    field.append('.');
                }
                field.append(node.getName());
            }
        }
        return field.toString();
    }

    private ResponseEntity<Object> validationResponse(List<FieldErrorDetail> errors, HttpHeaders headers,
            WebRequest request) {
        List<FieldErrorDetail> sorted = errors.stream()
                .sorted(Comparator.comparing(FieldErrorDetail::field, Comparator.nullsFirst(Comparator.naturalOrder()))
                        .thenComparing(FieldErrorDetail::message, Comparator.nullsFirst(Comparator.naturalOrder())))
                .toList();
        // Solo los campos: nunca los valores enviados.
        log.info("validation_error fields={} path={}", sorted.stream().map(FieldErrorDetail::field).toList(),
                pathOf(request));
        Map<String, Object> extensions = new LinkedHashMap<>();
        extensions.put("errors", sorted);
        ProblemDetail problem = problems.create(HttpStatus.BAD_REQUEST, ErrorCode.VALIDATION_ERROR,
                ErrorCode.VALIDATION_ERROR.message(), pathOf(request), extensions);
        return handleExceptionInternal(new IllegalArgumentException("validation"), problem, headers,
                HttpStatus.BAD_REQUEST, request);
    }

    // ---------- Persistencia y concurrencia ----------

    @ExceptionHandler({OptimisticLockingFailureException.class, PessimisticLockingFailureException.class})
    ResponseEntity<Object> handleLocking(RuntimeException ex, HttpServletRequest request) {
        log.warn("concurrent_modification type={} path={}", ex.getClass().getSimpleName(), request.getRequestURI());
        return respond(HttpStatus.CONFLICT, new HttpHeaders(),
                problems.of(HttpStatus.CONFLICT, ErrorCode.CONCURRENT_MODIFICATION, request.getRequestURI()));
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    ResponseEntity<Object> handleDataIntegrity(DataIntegrityViolationException ex, HttpServletRequest request) {
        log.warn("data_conflict constraint={} path={}", constraintName(ex), request.getRequestURI());
        return respond(HttpStatus.CONFLICT, new HttpHeaders(),
                problems.of(HttpStatus.CONFLICT, ErrorCode.DATA_CONFLICT, request.getRequestURI()));
    }

    private static String constraintName(Throwable ex) {
        for (Throwable cause = ex; cause != null; cause = cause.getCause()) {
            if (cause instanceof org.hibernate.exception.ConstraintViolationException violation
                    && violation.getConstraintName() != null) {
                return violation.getConstraintName();
            }
        }
        return "unknown";
    }

    /**
     * Violacion de un {@code CHECK} de MySQL (error 3819). A diferencia de las claves unica o foranea, el conector no la
     * clasifica como integridad y Spring la entrega como {@code UncategorizedSQLException}: es un conflicto de datos
     * del cliente (409 {@code DATA_CONFLICT}), no un error del servidor.
     */
    static final int MYSQL_CHECK_CONSTRAINT_VIOLATED = 3819;

    static boolean isCheckConstraintViolation(Throwable ex) {
        for (Throwable cause = ex; cause != null; cause = cause.getCause()) {
            if (cause instanceof java.sql.SQLException sql && sql.getErrorCode() == MYSQL_CHECK_CONSTRAINT_VIOLATED) {
                return true;
            }
            if (cause.getCause() == cause) {
                break;
            }
        }
        return false;
    }

    // ---------- Resto ----------

    @ExceptionHandler(Exception.class)
    ResponseEntity<Object> handleUnexpected(Exception ex, HttpServletRequest request) {
        if (isCheckConstraintViolation(ex)) {
            log.warn("data_conflict constraint=CHECK mysqlError={} path={}", MYSQL_CHECK_CONSTRAINT_VIOLATED,
                    request.getRequestURI());
            return respond(HttpStatus.CONFLICT, new HttpHeaders(),
                    problems.of(HttpStatus.CONFLICT, ErrorCode.DATA_CONFLICT, request.getRequestURI()));
        }
        String requestId = ProblemDetailFactory.currentRequestId();
        log.error("unexpected_error requestId={} path={}", requestId, request.getRequestURI(), ex);
        return respond(HttpStatus.INTERNAL_SERVER_ERROR, new HttpHeaders(), problems.of(
                HttpStatus.INTERNAL_SERVER_ERROR, ErrorCode.INTERNAL_ERROR, request.getRequestURI(), requestId));
    }

    /**
     * Excepciones estandar de Spring MVC (cuerpo ilegible, parametro faltante, 404, 405...): mismo formato,
     * sin el texto de Jackson ni del framework.
     */
    @Override
    protected ResponseEntity<Object> handleExceptionInternal(Exception ex, Object body, HttpHeaders headers,
            HttpStatusCode statusCode, WebRequest request) {
        ProblemDetail problem;
        if (body instanceof ProblemDetail ready && ready.getProperties() != null
                && ready.getProperties().containsKey("code")) {
            problem = ready;
        } else {
            ErrorCode code = codeFor(statusCode);
            if (statusCode.is5xxServerError()) {
                log.error("server_error status={} path={}", statusCode.value(), pathOf(request), ex);
            } else {
                log.info("request_error status={} type={} path={}", statusCode.value(),
                        ex.getClass().getSimpleName(), pathOf(request));
            }
            String detail = code == ErrorCode.INTERNAL_ERROR
                    ? code.message(ProblemDetailFactory.currentRequestId()) : code.message();
            problem = problems.create(statusCode, code, detail, pathOf(request), null);
        }
        return respond(statusCode, headers, problem);
    }

    private static ErrorCode codeFor(HttpStatusCode status) {
        return switch (status.value()) {
            case 404 -> ErrorCode.NOT_FOUND;
            case 405 -> ErrorCode.METHOD_NOT_ALLOWED;
            case 415 -> ErrorCode.UNSUPPORTED_MEDIA_TYPE;
            default -> status.is5xxServerError() ? ErrorCode.INTERNAL_ERROR : ErrorCode.MALFORMED_REQUEST;
        };
    }

    private static String pathOf(WebRequest request) {
        return request instanceof ServletWebRequest servlet ? servlet.getRequest().getRequestURI() : "";
    }

    private static ResponseEntity<Object> respond(HttpStatusCode status, HttpHeaders headers, ProblemDetail problem) {
        HttpHeaders out = new HttpHeaders();
        out.putAll(headers);
        out.setContentType(MediaType.APPLICATION_PROBLEM_JSON);
        return new ResponseEntity<>(problem, out, status);
    }
}
