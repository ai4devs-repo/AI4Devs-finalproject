package co.prestalab.auth.repository;

import co.prestalab.auth.domain.SessionRevokeReason;
import co.prestalab.auth.entity.RefreshToken;
import jakarta.persistence.LockModeType;
import java.time.LocalDateTime;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * Sesiones con refresh token (ADR 0001 D-19, D-20, D-22). Sin {@code @SQLRestriction} en {@link RefreshToken}: cada
 * consulta filtra {@code deleted_at} de forma explicita. Prohibido invocar {@code delete*} (ArchitectureTest): una
 * sesion se cierra con {@link RefreshToken#revoke}.
 *
 * <p>Orden de bloqueo (ADR 2.4): users, loans y por ultimo refresh_tokens. Las consultas {@code ForUpdate} bloquean
 * <b>solo</b> filas de {@code refresh_tokens}: no hacen JOIN ni {@code @EntityGraph} sobre {@code user}, porque un
 * {@code SELECT ... FOR UPDATE} con JOIN bloquearia tambien la fila de {@code users} y la renovacion podria
 * interbloquearse con el inicio de sesion o la baja. La cuenta se lee despues por llave primaria, sin bloquear.
 *
 * <p>Los hash se pasan como el {@code byte[]} de 32 bytes de {@code MessageDigest} (SHA-256).
 */
public interface RefreshTokenRepository extends JpaRepository<RefreshToken, Long> {

    /** Renovacion y cierre de sesion: sesion cuyo token vigente es {@code hash} (uk_refresh_tokens_token_hash). */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from RefreshToken t where t.tokenHash = :hash and t.deletedAt is null")
    Optional<RefreshToken> findByTokenHashForUpdate(@Param("hash") byte[] hash);

    /**
     * Deteccion de reutilizacion: sesion cuyo token rotado inmediatamente antes es {@code hash}. Se bloquea porque,
     * si aparece, se cierra con REUSE_DETECTED. Usa {@code uk_refresh_tokens_previous_hash}.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from RefreshToken t where t.previousTokenHash = :hash and t.deletedAt is null")
    Optional<RefreshToken> findByPreviousTokenHashForUpdate(@Param("hash") byte[] hash);

    /**
     * Sesion abierta (sin revocar y sin borrado logico) del usuario, vigente o vencida: a lo sumo una por
     * {@code uk_refresh_tokens_active_user}. La usan el inicio de sesion (tras bloquear {@code users}), la baja de la
     * cuenta y el cierre administrativo. Acceso {@code const} por el unico; no bloquea otras sesiones del usuario.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from RefreshToken t where t.activeUserId = :userId")
    Optional<RefreshToken> findOpenByUserIdForUpdate(@Param("userId") Long userId);

    /** Igual que {@link #findOpenByUserIdForUpdate(Long)} pero sin bloquear (lecturas de administracion). */
    @Query("select t from RefreshToken t where t.activeUserId = :userId")
    Optional<RefreshToken> findOpenByUserId(@Param("userId") Long userId);

    /**
     * Comprobacion de cuenta y sesion de {@code ActiveSessionInterceptor} en toda peticion autenticada (D-20): una
     * sola consulta por llave primaria de {@code refresh_tokens} ({@code sid}) unida a {@code users} por llave
     * primaria, sin bloqueo y sin cache. {@code userId} ({@code sub}) impide usar un {@code sid} ajeno. Proyeccion:
     * no carga entidades ni dispara consultas adicionales.
     */
    @Query("""
            select t.revokedAt as revokedAt, t.revokeReason as revokeReason, t.expiresAt as expiresAt,
                   t.sessionExpiresAt as sessionExpiresAt, t.deletedAt as sessionDeletedAt,
                   u.deletedAt as userDeletedAt
            from RefreshToken t join t.user u
            where t.id = :sid and u.id = :userId""")
    Optional<SessionStatusView> findSessionStatus(@Param("sid") Long sid, @Param("userId") Long userId);

    /** Estado de una sesion y de su cuenta, tal como lo necesita la comprobacion por peticion. */
    interface SessionStatusView {

        LocalDateTime getRevokedAt();

        SessionRevokeReason getRevokeReason();

        LocalDateTime getExpiresAt();

        LocalDateTime getSessionExpiresAt();

        LocalDateTime getSessionDeletedAt();

        LocalDateTime getUserDeletedAt();
    }
}
