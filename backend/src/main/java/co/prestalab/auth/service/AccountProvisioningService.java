package co.prestalab.auth.service;

import co.prestalab.auth.domain.StrongPasswordValidator;
import co.prestalab.auth.entity.User;
import co.prestalab.auth.repository.UserRepository;
import co.prestalab.shared.security.Role;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.regex.Pattern;
import javax.sql.DataSource;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

/**
 * Altas de cuentas provistas por la institucion, fuera del registro publico: las cuentas de demostracion (ADR 2.8) y
 * el primer ADMIN de produccion (ADR 2.6.8). Nunca modifica una cuenta existente: no cambia contrasenas, no reactiva
 * bajas y no cambia roles. Nada de lo que recibe (contrasenas, hash) se escribe en el log.
 *
 * <p>Sin {@code @Transactional}: cada operacion del repositorio confirma por su cuenta, de modo que la violacion de
 * {@code uk_users_email} de dos arranques simultaneos se captura sin dejar una transaccion marcada para revertir.
 */
@Service
@RequiredArgsConstructor
public class AccountProvisioningService {

    static final String BOOTSTRAP_LOCK = "prestalab_admin_bootstrap";
    private static final int LOCK_TIMEOUT_SECONDS = 10;
    private static final Pattern BCRYPT = Pattern.compile("^\\$2[aby]\\$\\d{2}\\$[./A-Za-z0-9]{53}$");
    private static final Logger log = LoggerFactory.getLogger(AccountProvisioningService.class);

    private final UserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final DataSource dataSource;

    /** Resultado del arranque del primer ADMIN. */
    public enum BootstrapResult { CREATED, ALREADY_PRESENT, MISSING_CONFIGURATION, INVALID_HASH, EMAIL_TAKEN }

    /** Cumple RN-01a.3 (8 caracteres, una letra y un numero). */
    public boolean isAcceptableSeedPassword(String password) {
        return password != null && !password.isBlank() && StrongPasswordValidator.isStrong(password);
    }

    /**
     * Crea la cuenta si el correo no existe (activa o dada de baja). BCrypt solo se calcula si hace falta.
     *
     * @return {@code true} si la creo; {@code false} si ya existia (incluida una carrera con otra instancia)
     */
    public boolean provisionIfMissing(String fullName, String email, String rawPassword, Role role) {
        String normalized = User.normalizeEmail(email);
        if (users.existsByEmail(normalized)) {
            return false;
        }
        try {
            users.saveAndFlush(User.provision(fullName, normalized, passwordEncoder.encode(rawPassword), role));
            log.info("account_provisioned role={}", role);
            return true;
        } catch (DataIntegrityViolationException ex) {
            log.info("account_provision_skipped reason=EMAIL_ALREADY_EXISTS race=true");
            return false;
        }
    }

    /**
     * Crea el primer ADMIN solo si no hay ningun ADMIN activo (RN-01a.4). Un bloqueo con nombre
     * ({@code GET_LOCK}) serializa varias instancias que arrancan a la vez; {@code uk_users_email} es la red final.
     * El hash debe ser BCrypt generado fuera del sistema.
     */
    public BootstrapResult bootstrapAdminIfNone(String email, String fullName, String passwordHash) {
        if (email == null || email.isBlank() || fullName == null || fullName.isBlank()
                || passwordHash == null || passwordHash.isBlank()) {
            return BootstrapResult.MISSING_CONFIGURATION;
        }
        if (!BCRYPT.matcher(passwordHash).matches()) {
            return BootstrapResult.INVALID_HASH;
        }
        try (Connection lockConnection = dataSource.getConnection()) {
            boolean locked = acquireLock(lockConnection);
            try {
                if (!locked) {
                    log.warn("admin_bootstrap_lock_unavailable");
                }
                return bootstrapLocked(email, fullName, passwordHash);
            } finally {
                if (locked) {
                    releaseLock(lockConnection);
                }
            }
        } catch (SQLException ex) {
            throw new IllegalStateException("No se pudo obtener el bloqueo del primer ADMIN", ex);
        }
    }

    private BootstrapResult bootstrapLocked(String email, String fullName, String passwordHash) {
        if (users.existsByRoleAndDeletedAtIsNull(Role.ADMIN)) {
            return BootstrapResult.ALREADY_PRESENT;
        }
        String normalized = User.normalizeEmail(email);
        if (users.existsByEmail(normalized)) {
            return BootstrapResult.EMAIL_TAKEN;
        }
        try {
            users.saveAndFlush(User.provision(fullName, normalized, passwordHash, Role.ADMIN));
            return BootstrapResult.CREATED;
        } catch (DataIntegrityViolationException ex) {
            return BootstrapResult.ALREADY_PRESENT;
        }
    }

    private static boolean acquireLock(Connection connection) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("SELECT GET_LOCK(?, ?)")) {
            statement.setString(1, BOOTSTRAP_LOCK);
            statement.setInt(2, LOCK_TIMEOUT_SECONDS);
            try (ResultSet result = statement.executeQuery()) {
                return result.next() && result.getInt(1) == 1;
            }
        }
    }

    private static void releaseLock(Connection connection) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("SELECT RELEASE_LOCK(?)")) {
            statement.setString(1, BOOTSTRAP_LOCK);
            statement.execute();
        }
    }
}
