package co.prestalab.auth.service;

import co.prestalab.auth.dto.RegisterRequest;
import co.prestalab.auth.dto.UserResponse;
import co.prestalab.auth.entity.User;
import co.prestalab.auth.exception.EmailAlreadyRegisteredException;
import co.prestalab.auth.mapper.UserMapper;
import co.prestalab.auth.repository.UserRepository;
import co.prestalab.auth.security.RegistrationRateLimiter;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Registro publico de estudiantes (HU-01a). */
@Service
@RequiredArgsConstructor
public class RegistrationService {

    static final String EMAIL_UNIQUE_CONSTRAINT = "uk_users_email";
    private static final Logger log = LoggerFactory.getLogger(RegistrationService.class);

    private final UserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final UserMapper mapper;
    private final RegistrationRateLimiter rateLimiter;

    /**
     * Crea una cuenta ESTUDIANTE. El limite por origen se aplica antes de cualquier consulta. El correo se normaliza
     * (recortado y en minusculas). Si dos registros simultaneos pasan la comprobacion previa, la restriccion
     * {@code uk_users_email} decide y el perdedor recibe el mismo 409 que un duplicado normal.
     *
     * @param clientIp origen de conexion de la peticion, para el limitador
     * @throws EmailAlreadyRegisteredException si el correo ya existe, incluso en una cuenta dada de baja
     * @throws co.prestalab.shared.exception.TooManyRequestsException si el origen agoto su cupo
     */
    @Transactional
    public UserResponse register(RegisterRequest request, String clientIp) {
        rateLimiter.checkAndRecord(clientIp);
        String email = User.normalizeEmail(request.email());
        if (users.existsByEmail(email)) {
            log.info("register_rejected reason=EMAIL_ALREADY_REGISTERED");
            throw new EmailAlreadyRegisteredException();
        }
        User user = User.registerStudent(request.fullName(), email, passwordEncoder.encode(request.password()));
        try {
            user = users.saveAndFlush(user);
        } catch (DataIntegrityViolationException ex) {
            if (violatesEmailUniqueness(ex)) {
                log.info("register_rejected reason=EMAIL_ALREADY_REGISTERED race=true");
                throw new EmailAlreadyRegisteredException();
            }
            throw ex;
        }
        log.info("register_success userId={} role={}", user.getId(), user.getRole());
        return mapper.toResponse(user);
    }

    private static boolean violatesEmailUniqueness(Throwable ex) {
        for (Throwable cause = ex; cause != null; cause = cause.getCause()) {
            if (cause instanceof org.hibernate.exception.ConstraintViolationException violation
                    && violation.getConstraintName() != null
                    && violation.getConstraintName().contains(EMAIL_UNIQUE_CONSTRAINT)) {
                return true;
            }
            if (cause.getMessage() != null && cause.getMessage().contains(EMAIL_UNIQUE_CONSTRAINT)) {
                return true;
            }
        }
        return false;
    }
}
