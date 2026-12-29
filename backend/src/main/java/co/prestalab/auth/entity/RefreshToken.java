package co.prestalab.auth.entity;

import co.prestalab.auth.domain.SessionRevokeReason;
import co.prestalab.shared.entity.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.Objects;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.SQLDelete;
import org.hibernate.type.SqlTypes;

/**
 * Sesion de inicio de sesion con su refresh token rotativo (tabla {@code refresh_tokens}, migracion V2; ADR 0001
 * D-19, D-22 y Anexo D.1). Una fila por sesion: cada renovacion rota el token dentro de la misma fila.
 *
 * <p>Invariantes que repiten los {@code CHECK} de la tabla para fallar antes de llegar a MySQL:
 * {@code expiresAt <= sessionExpiresAt}; rotada si y solo si hay hash previo y {@code lastRotatedAt}; revocacion con
 * instante y motivo juntos; {@code revokedBy} solo con CLOSED_BY_ADMIN (obligatorio) o ACCOUNT_DISABLED; EXPIRED
 * solo si ya vencio.
 *
 * <p>Instantes truncados a segundos: las columnas son {@code DATETIME} sin fracciones y MySQL redondea (no trunca)
 * las fracciones, lo que podria igualar {@code last_rotated_at} y {@code expires_at} en el limite. Truncar mantiene
 * iguales el valor en memoria y el de la base, y estrictos los {@code CHECK}.
 *
 * <p>Borrado logico: sin {@code @SQLRestriction} (ADR R-7); {@code deleted_at} no se usa en los flujos (una sesion
 * termina por {@code revoked_at} o por vencimiento) y los repositorios lo filtran de forma explicita.
 * {@code @SQLDelete} es solo una red de seguridad contra el borrado fisico. La sesion unica por usuario la garantiza
 * {@code uk_refresh_tokens_active_user} sobre la columna generada {@code active_user_id}, que aqui es de solo
 * lectura y solo se usa en consultas.
 */
@Entity
@Table(name = "refresh_tokens")
@SQLDelete(sql = "UPDATE refresh_tokens SET deleted_at = CURRENT_TIMESTAMP WHERE id = ? AND deleted_at IS NULL")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class RefreshToken extends BaseEntity {

    /** Longitud del resumen SHA-256 en bytes ({@code BINARY(32)}). */
    public static final int TOKEN_HASH_LENGTH = 32;

    /** Duena de la sesion. LAZY: la renovacion bloquea solo esta fila y lee {@code users} aparte, sin bloquear. */
    @Getter(AccessLevel.NONE)
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false, updatable = false)
    private User user;

    @Getter(AccessLevel.NONE)
    @JdbcTypeCode(SqlTypes.BINARY)
    @Column(name = "token_hash", nullable = false, length = TOKEN_HASH_LENGTH, unique = true)
    private byte[] tokenHash;

    @Getter(AccessLevel.NONE)
    @JdbcTypeCode(SqlTypes.BINARY)
    @Column(name = "previous_token_hash", length = TOKEN_HASH_LENGTH, unique = true)
    private byte[] previousTokenHash;

    @Column(name = "rotation_count", nullable = false)
    private int rotationCount;

    /** Vencimiento deslizante del token vigente: {@code MIN(ultima rotacion + vida del refresh, sessionExpiresAt)}. */
    @Column(name = "expires_at", nullable = false)
    private LocalDateTime expiresAt;

    /** Vida maxima absoluta de la sesion, fijada al iniciar sesion segun el rol. No cambia con las rotaciones. */
    @Column(name = "session_expires_at", nullable = false, updatable = false)
    private LocalDateTime sessionExpiresAt;

    @Column(name = "last_rotated_at")
    private LocalDateTime lastRotatedAt;

    @Column(name = "revoked_at")
    private LocalDateTime revokedAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "revoke_reason")
    private SessionRevokeReason revokeReason;

    /** ADMIN que cerro la sesion. Referencia por id: solo es un dato de auditoria, no se navega. */
    @Column(name = "revoked_by")
    private Long revokedBy;

    /** Columna generada por MySQL (sesion abierta del usuario). Solo para consultas; nunca se escribe. */
    @Getter(AccessLevel.NONE)
    @Column(name = "active_user_id", insertable = false, updatable = false)
    private Long activeUserId;

    private RefreshToken(User user, byte[] tokenHash, LocalDateTime expiresAt, LocalDateTime sessionExpiresAt) {
        this.user = user;
        this.tokenHash = tokenHash;
        this.rotationCount = 0;
        this.expiresAt = expiresAt;
        this.sessionExpiresAt = sessionExpiresAt;
    }

    /**
     * Abre una sesion nueva. {@code now} sale del {@code Clock} de la aplicacion, el mismo que fija
     * {@code created_at} (A-3), y {@code sessionMaxLifetime} es la vida maxima del rol de la cuenta en este momento.
     */
    public static RefreshToken open(User user, byte[] tokenHash, LocalDateTime now, Duration refreshTokenTtl,
            Duration sessionMaxLifetime) {
        Objects.requireNonNull(user, "user");
        if (!user.isActive()) {
            throw new IllegalStateException("Una cuenta dada de baja no abre sesiones");
        }
        LocalDateTime start = truncate(now);
        LocalDateTime sessionExpiresAt = start.plus(requirePositive(sessionMaxLifetime, "sessionMaxLifetime"));
        LocalDateTime expiresAt = min(start.plus(requirePositive(refreshTokenTtl, "refreshTokenTtl")),
                sessionExpiresAt);
        return new RefreshToken(user, copyHash(tokenHash, "tokenHash"), expiresAt, sessionExpiresAt);
    }

    /**
     * Rota el token: el vigente pasa a {@code previousTokenHash} (para detectar su reutilizacion) y el vencimiento se
     * desliza sin superar la vida maxima. Solo una sesion utilizable puede rotar.
     */
    public void rotate(byte[] newTokenHash, LocalDateTime now, Duration refreshTokenTtl) {
        byte[] next = copyHash(newTokenHash, "newTokenHash");
        LocalDateTime at = truncate(now);
        if (!isUsableAt(at)) {
            throw new IllegalStateException("Solo rota una sesion abierta y vigente");
        }
        if (Arrays.equals(next, tokenHash)) {
            throw new IllegalArgumentException("El token rotado debe ser distinto del vigente");
        }
        this.previousTokenHash = this.tokenHash;
        this.tokenHash = next;
        this.rotationCount++;
        this.lastRotatedAt = at;
        this.expiresAt = min(at.plus(requirePositive(refreshTokenTtl, "refreshTokenTtl")), sessionExpiresAt);
    }

    /**
     * Cierra la sesion. {@code revokedBy} es el ADMIN que la cierra: obligatorio con CLOSED_BY_ADMIN, opcional con
     * ACCOUNT_DISABLED (NULL si la baja la detecto la renovacion) y prohibido con los demas motivos.
     */
    public void revoke(SessionRevokeReason reason, LocalDateTime now, Long revokedBy) {
        Objects.requireNonNull(reason, "reason");
        LocalDateTime at = truncate(now);
        if (isRevoked()) {
            throw new IllegalStateException("La sesion ya esta cerrada");
        }
        if (revokedBy != null && !reason.allowsRevokedBy()) {
            throw new IllegalArgumentException("revokedBy solo aplica a CLOSED_BY_ADMIN o ACCOUNT_DISABLED");
        }
        if (revokedBy == null && reason.requiresRevokedBy()) {
            throw new IllegalArgumentException("CLOSED_BY_ADMIN exige el ADMIN que cierra la sesion");
        }
        if (reason == SessionRevokeReason.EXPIRED && !isExpiredAt(at)) {
            throw new IllegalStateException("Solo se cierra como EXPIRED una sesion vencida");
        }
        this.revokedAt = at;
        this.revokeReason = reason;
        this.revokedBy = revokedBy;
    }

    public boolean isRevoked() {
        return revokedAt != null;
    }

    /** Vencida por inactividad o por vida maxima ({@code expiresAt <= sessionExpiresAt}, asi que basta uno). */
    public boolean isExpiredAt(LocalDateTime now) {
        return !truncate(now).isBefore(expiresAt);
    }

    /** Abierta (sin revocar ni borrado logico) y sin vencer. */
    public boolean isUsableAt(LocalDateTime now) {
        return !isRevoked() && !isDeleted() && !isExpiredAt(now);
    }

    /** Id de la duena sin inicializar el proxy LAZY de {@link User}. */
    public Long getUserId() {
        return user.getId();
    }

    /** Ultima actividad conocida: la ultima rotacion o, si nunca roto, el inicio de sesion (409 de SH-10). */
    public LocalDateTime getLastActivityAt() {
        return lastRotatedAt != null ? lastRotatedAt : getCreatedAt();
    }

    public byte[] getTokenHash() {
        return tokenHash == null ? null : tokenHash.clone();
    }

    public byte[] getPreviousTokenHash() {
        return previousTokenHash == null ? null : previousTokenHash.clone();
    }

    private static byte[] copyHash(byte[] hash, String field) {
        if (hash == null || hash.length != TOKEN_HASH_LENGTH) {
            throw new IllegalArgumentException(field + " debe ser un SHA-256 de " + TOKEN_HASH_LENGTH + " bytes");
        }
        return hash.clone();
    }

    private static Duration requirePositive(Duration duration, String field) {
        if (duration == null || duration.isNegative() || duration.isZero()) {
            throw new IllegalArgumentException(field + " debe ser positiva");
        }
        return duration;
    }

    private static LocalDateTime truncate(LocalDateTime instant) {
        return Objects.requireNonNull(instant, "now").truncatedTo(ChronoUnit.SECONDS);
    }

    private static LocalDateTime min(LocalDateTime a, LocalDateTime b) {
        return a.isBefore(b) ? a : b;
    }
}
