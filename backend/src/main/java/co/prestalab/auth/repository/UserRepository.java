package co.prestalab.auth.repository;

import co.prestalab.auth.entity.User;
import co.prestalab.shared.security.Role;
import jakarta.persistence.LockModeType;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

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

    /**
     * Inicio de sesion: bloquea la fila de la cuenta activa ({@code FOR UPDATE}) antes de tocar sus sesiones (orden de
     * bloqueo users, loans, refresh_tokens; ADR 2.4). Si una baja confirmo en medio, no devuelve nada.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select u from User u where u.id = :id and u.deletedAt is null")
    Optional<User> findActiveByIdForUpdate(@Param("id") Long id);

    /** Primer ADMIN (ADR 2.6.8): hay al menos una cuenta activa con el rol. */
    boolean existsByRoleAndDeletedAtIsNull(Role role);

    /** Cuentas activas con alguno de los correos (ya normalizados), por {@code uk_users_email}. */
    List<User> findAllByEmailInAndDeletedAtIsNull(Collection<String> emails);

    /** Ids de las cuentas activas con alguno de los roles (alertas a ENCARGADO); usa {@code idx_users_role_deleted_at}. */
    @Query("select u.id from User u where u.role in :roles and u.deletedAt is null order by u.id")
    List<Long> findActiveIdsByRoleIn(@Param("roles") Collection<Role> roles);
}
