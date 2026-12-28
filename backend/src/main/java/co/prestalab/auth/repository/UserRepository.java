package co.prestalab.auth.repository;

import co.prestalab.auth.entity.User;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Cuentas de usuario. Sin {@code @SQLRestriction} en {@link User} (ADR 0001, R-7): cada consulta indica si incluye
 * las cuentas dadas de baja. Los correos se pasan ya normalizados con {@link User#normalizeEmail(String)}.
 * Prohibido invocar {@code delete*} (ArchitectureTest): la baja es {@code User#softDelete(Clock)}.
 */
public interface UserRepository extends JpaRepository<User, Long> {

    /** Registro (RN-01a.2): el correo queda tomado tambien por cuentas dadas de baja, como {@code uk_users_email}. */
    boolean existsByEmail(String email);

    /** Inicio de sesion: una cuenta dada de baja se trata como inexistente (RN-01b.2). Usa {@code uk_users_email}. */
    Optional<User> findByEmailAndDeletedAtIsNull(String email);

    /** Cuenta activa por llave primaria (perfil propio, sesion vigente). */
    Optional<User> findByIdAndDeletedAtIsNull(Long id);
}
