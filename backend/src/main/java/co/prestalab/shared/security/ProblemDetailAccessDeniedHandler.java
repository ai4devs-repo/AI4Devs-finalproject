package co.prestalab.shared.security;

import co.prestalab.shared.exception.ErrorCode;
import co.prestalab.shared.exception.ProblemDetailFactory;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.stereotype.Component;

/** 403 {@code ACCESS_DENIED} ("Acceso denegado") en formato {@code ProblemDetail} para reglas por URL. */
@Component
@RequiredArgsConstructor
public class ProblemDetailAccessDeniedHandler implements AccessDeniedHandler {

    private static final Logger log = LoggerFactory.getLogger(ProblemDetailAccessDeniedHandler.class);

    private final ProblemDetailFactory problems;

    @Override
    public void handle(HttpServletRequest request, HttpServletResponse response,
            AccessDeniedException accessDeniedException) throws IOException {
        log.info("access_denied path={}", request.getRequestURI());
        problems.write(request, response, HttpStatus.FORBIDDEN, ErrorCode.ACCESS_DENIED);
    }
}
