package co.prestalab.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import co.prestalab.auth.domain.SessionRevokeReason;
import co.prestalab.auth.entity.RefreshToken;
import co.prestalab.auth.entity.User;
import co.prestalab.auth.repository.RefreshTokenRepository;
import co.prestalab.auth.repository.RefreshTokenRepository.SessionStatusView;
import co.prestalab.auth.repository.UserRepository;
import co.prestalab.shared.security.Role;
import co.prestalab.support.AbstractMySqlIT;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.hibernate.Hibernate;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * PLAB-48: migracion V2__refresh_tokens.sql contra MySQL 8 real (Flyway + ddl-auto=validate), mapeo de
 * {@link RefreshToken} y consultas de {@link RefreshTokenRepository}. Contenedor compartido y sin borrar datos:
 * cada prueba crea sus propias cuentas con correos unicos.
 */
@SpringBootTest
@ActiveProfiles("dev")
class RefreshTokensMigrationIT extends AbstractMySqlIT {

    private static final String HASH = "$2a$10$abcdefghijklmnopqrstuuJ7d0O7q7JcQ0vF1m8m8m8m8m8m8m8m8";
    private static final Duration REFRESH_TTL = Duration.ofMinutes(30);
    private static final Duration STUDENT_LIFETIME = Duration.ofHours(1);
    private static final SecureRandom RANDOM = new SecureRandom();

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private UserRepository users;

    @Autowired
    private RefreshTokenRepository tokens;

    @Autowired
    private TransactionTemplate tx;

    @Autowired
    private Clock clock;

    @PersistenceContext
    private EntityManager em;

    // ---------------------------------------------------------------- esquema

    @Test
    void flywayAppliedV2Successfully() {
        Integer applied = jdbc.queryForObject(
                "SELECT COUNT(*) FROM flyway_schema_history WHERE version = '2' AND script = 'V2__refresh_tokens.sql' "
                        + "AND success = 1", Integer.class);
        assertThat(applied).isEqualTo(1);
    }

    @Test
    void tableIsInnoDbWithUtf8mb4() {
        Map<String, Object> table = jdbc.queryForMap(
                "SELECT ENGINE, TABLE_COLLATION FROM information_schema.TABLES "
                        + "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'refresh_tokens'");
        assertThat(table.get("ENGINE")).isEqualTo("InnoDB");
        assertThat(table.get("TABLE_COLLATION")).isEqualTo("utf8mb4_0900_ai_ci");
    }

    @Test
    void columnsMatchTheDataModel() {
        Map<String, Map<String, Object>> columns = new HashMap<>();
        jdbc.queryForList("SELECT COLUMN_NAME, COLUMN_TYPE, IS_NULLABLE, COLUMN_DEFAULT, EXTRA, GENERATION_EXPRESSION "
                        + "FROM information_schema.COLUMNS "
                        + "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'refresh_tokens'")
                .forEach(row -> columns.put((String) row.get("COLUMN_NAME"), row));

        assertThat(columns).hasSize(15);
        assertColumn(columns, "id", "bigint", "NO");
        assertThat(columns.get("id").get("EXTRA")).isEqualTo("auto_increment");
        assertColumn(columns, "user_id", "bigint", "NO");
        assertColumn(columns, "token_hash", "binary(32)", "NO");
        assertColumn(columns, "previous_token_hash", "binary(32)", "YES");
        assertColumn(columns, "rotation_count", "int", "NO");
        assertThat(columns.get("rotation_count").get("COLUMN_DEFAULT")).isEqualTo("0");
        assertColumn(columns, "expires_at", "datetime", "NO");
        assertColumn(columns, "session_expires_at", "datetime", "NO");
        assertColumn(columns, "last_rotated_at", "datetime", "YES");
        assertColumn(columns, "revoked_at", "datetime", "YES");
        assertColumn(columns, "revoke_reason",
                "enum('LOGOUT','REUSE_DETECTED','ACCOUNT_DISABLED','REPLACED','EXPIRED','CLOSED_BY_ADMIN')", "YES");
        assertColumn(columns, "revoked_by", "bigint", "YES");
        assertColumn(columns, "active_user_id", "bigint", "YES");
        assertThat((String) columns.get("active_user_id").get("EXTRA")).isEqualToIgnoringCase("STORED GENERATED");
        assertThat((String) columns.get("active_user_id").get("GENERATION_EXPRESSION"))
                .contains("`revoked_at` is null").contains("`deleted_at` is null").contains("`user_id`");
        assertColumn(columns, "created_at", "datetime", "NO");
        assertThat(columns.get("created_at").get("COLUMN_DEFAULT")).isEqualTo("CURRENT_TIMESTAMP");
        assertColumn(columns, "updated_at", "datetime", "YES");
        assertThat((String) columns.get("updated_at").get("EXTRA")).containsIgnoringCase("on update CURRENT_TIMESTAMP");
        assertColumn(columns, "deleted_at", "datetime", "YES");
    }

    @Test
    void uniqueAndForeignKeyIndexesExist() {
        List<Map<String, Object>> index = jdbc.queryForList(
                "SELECT INDEX_NAME, NON_UNIQUE, SEQ_IN_INDEX, COLUMN_NAME FROM information_schema.STATISTICS "
                        + "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'refresh_tokens' "
                        + "ORDER BY INDEX_NAME, SEQ_IN_INDEX");

        assertThat(index).extracting(r -> r.get("INDEX_NAME") + ":" + r.get("NON_UNIQUE") + ":"
                        + r.get("SEQ_IN_INDEX") + ":" + r.get("COLUMN_NAME"))
                .containsExactly(
                        "idx_refresh_tokens_revoked_by:1:1:revoked_by",
                        "idx_refresh_tokens_user_created:1:1:user_id",
                        "idx_refresh_tokens_user_created:1:2:created_at",
                        "PRIMARY:0:1:id",
                        "uk_refresh_tokens_active_user:0:1:active_user_id",
                        "uk_refresh_tokens_previous_hash:0:1:previous_token_hash",
                        "uk_refresh_tokens_token_hash:0:1:token_hash");
    }

    @Test
    void foreignKeysReferenceUsersWithRestrict() {
        List<Map<String, Object>> fks = jdbc.queryForList(
                "SELECT rc.CONSTRAINT_NAME, rc.REFERENCED_TABLE_NAME, rc.DELETE_RULE, rc.UPDATE_RULE, kcu.COLUMN_NAME "
                        + "FROM information_schema.REFERENTIAL_CONSTRAINTS rc "
                        + "JOIN information_schema.KEY_COLUMN_USAGE kcu "
                        + "  ON kcu.CONSTRAINT_SCHEMA = rc.CONSTRAINT_SCHEMA "
                        + " AND kcu.CONSTRAINT_NAME = rc.CONSTRAINT_NAME AND kcu.TABLE_NAME = rc.TABLE_NAME "
                        + "WHERE rc.CONSTRAINT_SCHEMA = DATABASE() AND rc.TABLE_NAME = 'refresh_tokens' "
                        + "ORDER BY rc.CONSTRAINT_NAME");

        assertThat(fks).extracting(r -> r.get("CONSTRAINT_NAME") + ":" + r.get("COLUMN_NAME") + "->"
                        + r.get("REFERENCED_TABLE_NAME") + ":" + r.get("DELETE_RULE") + ":" + r.get("UPDATE_RULE"))
                .containsExactly(
                        "fk_refresh_tokens_revoked_by:revoked_by->users:RESTRICT:RESTRICT",
                        "fk_refresh_tokens_user:user_id->users:RESTRICT:RESTRICT");
    }

    @Test
    void checkConstraintsExist() {
        List<String> checks = jdbc.queryForList(
                "SELECT CONSTRAINT_NAME FROM information_schema.TABLE_CONSTRAINTS WHERE TABLE_SCHEMA = DATABASE() "
                        + "AND TABLE_NAME = 'refresh_tokens' AND CONSTRAINT_TYPE = 'CHECK' ORDER BY CONSTRAINT_NAME",
                String.class);
        assertThat(checks).containsExactly(
                "chk_refresh_tokens_expiry",
                "chk_refresh_tokens_hash_distinct",
                "chk_refresh_tokens_revocation",
                "chk_refresh_tokens_rotation");
    }

    // ---------------------------------------------------------------- integridad referencial y CHECK

    @Test
    void sessionOfAnUnknownUserIsRejectedByTheForeignKey() {
        Row row = Row.valid(Long.MAX_VALUE, now());
        assertThatThrownBy(() -> insertRaw(row))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("fk_refresh_tokens_user");

        Row closedByGhost = Row.valid(newUser(Role.ESTUDIANTE).getId(), now())
                .revoked(now(), "CLOSED_BY_ADMIN", Long.MAX_VALUE);
        assertThatThrownBy(() -> insertRaw(closedByGhost))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("fk_refresh_tokens_revoked_by");
    }

    @Test
    void expiryChecksRejectASlidingExpiryBeyondTheMaxLifetime() {
        LocalDateTime now = now();
        Long userId = newUser(Role.ESTUDIANTE).getId();

        Row beyond = Row.valid(userId, now);
        beyond.expiresAt = beyond.sessionExpiresAt.plusSeconds(1);
        assertViolates(beyond, "chk_refresh_tokens_expiry");

        Row maxLifetimeBeforeLogin = Row.valid(userId, now);
        maxLifetimeBeforeLogin.sessionExpiresAt = now;
        maxLifetimeBeforeLogin.expiresAt = now;
        assertViolates(maxLifetimeBeforeLogin, "chk_refresh_tokens_expiry");
    }

    @Test
    void rotationChecksKeepCounterHashAndInstantConsistent() {
        LocalDateTime now = now();
        Long userId = newUser(Role.ESTUDIANTE).getId();

        Row rotatedWithoutPrevious = Row.valid(userId, now);
        rotatedWithoutPrevious.rotationCount = 1;
        rotatedWithoutPrevious.lastRotatedAt = now.plusMinutes(1);
        assertViolates(rotatedWithoutPrevious, "chk_refresh_tokens_rotation");

        Row previousWithoutCounter = Row.valid(userId, now);
        previousWithoutCounter.previousHash = randomHash();
        assertViolates(previousWithoutCounter, "chk_refresh_tokens_rotation");

        Row rotatedAfterExpiry = Row.valid(userId, now);
        rotatedAfterExpiry.rotationCount = 1;
        rotatedAfterExpiry.previousHash = randomHash();
        rotatedAfterExpiry.lastRotatedAt = rotatedAfterExpiry.expiresAt;
        assertViolates(rotatedAfterExpiry, "chk_refresh_tokens_rotation");

        Row negative = Row.valid(userId, now);
        negative.rotationCount = -1;
        assertViolates(negative, "chk_refresh_tokens_rotation");

        Row sameHash = Row.valid(userId, now);
        sameHash.rotationCount = 1;
        sameHash.previousHash = sameHash.tokenHash;
        sameHash.lastRotatedAt = now.plusMinutes(1);
        assertViolates(sameHash, "chk_refresh_tokens_hash_distinct");
    }

    @Test
    void revocationChecksEnforceReasonAndRevokedByRules() {
        LocalDateTime now = now();
        Long userId = newUser(Role.ESTUDIANTE).getId();
        Long adminId = newUser(Role.ADMIN).getId();

        assertViolates(Row.valid(userId, now).revoked(now, null, null), "chk_refresh_tokens_revocation");
        Row reasonWithoutInstant = Row.valid(userId, now).revoked(null, "LOGOUT", null);
        assertViolates(reasonWithoutInstant, "chk_refresh_tokens_revocation");
        Row openWithRevokedBy = Row.valid(userId, now).revoked(null, null, adminId);
        assertViolates(openWithRevokedBy, "chk_refresh_tokens_revocation");
        assertViolates(Row.valid(userId, now).revoked(now, "LOGOUT", adminId), "chk_refresh_tokens_revocation");
        assertViolates(Row.valid(userId, now).revoked(now, "CLOSED_BY_ADMIN", null), "chk_refresh_tokens_revocation");
        // EXPIRED solo con revoked_at >= expires_at.
        assertViolates(Row.valid(userId, now).revoked(now.plusMinutes(5), "EXPIRED", null),
                "chk_refresh_tokens_revocation");
        assertThatThrownBy(() -> insertRaw(Row.valid(userId, now).revoked(now, "SIGNED_OUT", null)))
                .isInstanceOf(DataAccessException.class).hasMessageContaining("revoke_reason");

        // Validas: cada una cerrada, asi que no chocan con la sesion unica.
        insertRaw(Row.valid(userId, now).revoked(now, "CLOSED_BY_ADMIN", adminId));
        insertRaw(Row.valid(userId, now).revoked(now, "ACCOUNT_DISABLED", adminId));
        insertRaw(Row.valid(userId, now).revoked(now, "ACCOUNT_DISABLED", null));
        Row expired = Row.valid(userId, now);
        insertRaw(expired.revoked(expired.expiresAt, "EXPIRED", null));
    }

    // ---------------------------------------------------------------- sesion unica

    @Test
    void onlyOneOpenSessionPerUserAndClosedOnesStayAsHistory() {
        User user = newUser(Role.ENCARGADO);
        LocalDateTime now = now();
        RefreshToken first = tokens.saveAndFlush(open(user, now));

        assertThat(activeUserIdOf(first.getId())).isEqualTo(user.getId());
        assertThatThrownBy(() -> tokens.saveAndFlush(open(user, now)))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("uk_refresh_tokens_active_user");

        // A-4 / SH-10: la sesion anterior se cierra con REPLACED y la nueva entra en la misma transaccion.
        Long secondId = tx.execute(s -> {
            tokens.findOpenByUserIdForUpdate(user.getId()).orElseThrow()
                    .revoke(SessionRevokeReason.REPLACED, now(), null);
            tokens.flush();
            return tokens.save(open(user, now())).getId();
        });

        assertThat(activeUserIdOf(first.getId())).isNull();
        assertThat(activeUserIdOf(secondId)).isEqualTo(user.getId());
        assertThat(tokens.findOpenByUserId(user.getId())).get().extracting(RefreshToken::getId).isEqualTo(secondId);
        Integer history = jdbc.queryForObject("SELECT COUNT(*) FROM refresh_tokens WHERE user_id = ?",
                Integer.class, user.getId());
        assertThat(history).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT revoke_reason FROM refresh_tokens WHERE id = ?", String.class,
                first.getId())).isEqualTo("REPLACED");
    }

    @Test
    void differentUsersEachKeepTheirOwnOpenSession() {
        LocalDateTime now = now();
        User ana = newUser(Role.ESTUDIANTE);
        User luis = newUser(Role.ESTUDIANTE);
        tokens.saveAndFlush(open(ana, now));
        tokens.saveAndFlush(open(luis, now));

        assertThat(tokens.findOpenByUserId(ana.getId())).isPresent();
        assertThat(tokens.findOpenByUserId(luis.getId())).isPresent();
    }

    // ---------------------------------------------------------------- mapeo y consultas

    @Test
    void persistsTheSessionWithBinaryHashesAndApplicationClockAudit() {
        User user = newUser(Role.ESTUDIANTE);
        LocalDateTime before = now().minusSeconds(1);
        byte[] hash = randomHash();

        RefreshToken saved = tokens.saveAndFlush(
                RefreshToken.open(user, hash, now(), REFRESH_TTL, STUDENT_LIFETIME));

        Map<String, Object> row = jdbc.queryForMap(
                "SELECT user_id, token_hash, rotation_count, expires_at, session_expires_at, created_at, updated_at, "
                        + "revoked_at, deleted_at FROM refresh_tokens WHERE id = ?", saved.getId());
        assertThat(row.get("user_id")).isEqualTo(user.getId());
        assertThat((byte[]) row.get("token_hash")).isEqualTo(hash);
        assertThat(row.get("rotation_count")).isEqualTo(0);
        assertThat((LocalDateTime) row.get("created_at")).isAfterOrEqualTo(before);
        assertThat(row.get("session_expires_at")).isEqualTo(saved.getSessionExpiresAt());
        assertThat(row.get("expires_at")).isEqualTo(saved.getExpiresAt());
        assertThat(Duration.between((LocalDateTime) row.get("created_at"),
                (LocalDateTime) row.get("session_expires_at"))).isBetween(Duration.ofMinutes(59), STUDENT_LIFETIME);
        assertThat(row.get("updated_at")).isNotNull();
        assertThat(row.get("revoked_at")).isNull();
        assertThat(row.get("deleted_at")).isNull();
    }

    @Test
    void rotationAndReuseDetectionFindTheSessionByCurrentOrPreviousHash() {
        User user = newUser(Role.ESTUDIANTE);
        byte[] first = randomHash();
        byte[] second = randomHash();
        Long id = tokens.saveAndFlush(RefreshToken.open(user, first, now(), REFRESH_TTL, STUDENT_LIFETIME)).getId();

        tx.executeWithoutResult(s -> tokens.findByTokenHashForUpdate(first).orElseThrow()
                .rotate(second, now(), REFRESH_TTL));

        tx.executeWithoutResult(s -> {
            assertThat(tokens.findByTokenHashForUpdate(first)).isEmpty();
            assertThat(tokens.findByTokenHashForUpdate(second)).get().extracting(RefreshToken::getId).isEqualTo(id);
            RefreshToken reused = tokens.findByPreviousTokenHashForUpdate(first).orElseThrow();
            assertThat(reused.getId()).isEqualTo(id);
            assertThat(reused.getRotationCount()).isEqualTo(1);
            assertThat(reused.getLastRotatedAt()).isNotNull();
        });
        Map<String, Object> row = jdbc.queryForMap(
                "SELECT token_hash, previous_token_hash, rotation_count FROM refresh_tokens WHERE id = ?", id);
        assertThat((byte[]) row.get("token_hash")).isEqualTo(second);
        assertThat((byte[]) row.get("previous_token_hash")).isEqualTo(first);
        assertThat(row.get("rotation_count")).isEqualTo(1);
    }

    @Test
    void lockingQueriesRequireATransaction() {
        assertThatThrownBy(() -> tokens.findByTokenHashForUpdate(randomHash()))
                .isInstanceOf(DataAccessException.class)
                .hasMessageContaining("transaction");
    }

    @Test
    void userIsLazyAndItsIdIsAvailableWithoutLoadingIt() {
        User user = newUser(Role.ESTUDIANTE);
        Long id = tokens.saveAndFlush(open(user, now())).getId();

        tx.executeWithoutResult(s -> {
            em.clear();
            RefreshToken token = tokens.findById(id).orElseThrow();
            assertThat(token.getUserId()).isEqualTo(user.getId());
            assertThat(Hibernate.isInitialized(readUserField(token))).isFalse();
        });
    }

    @Test
    void sessionStatusReadsSessionAndAccountInOneQueryAndRejectsAForeignSid() {
        User user = newUser(Role.ESTUDIANTE);
        User other = newUser(Role.ESTUDIANTE);
        RefreshToken session = tokens.saveAndFlush(open(user, now()));

        SessionStatusView open = tokens.findSessionStatus(session.getId(), user.getId()).orElseThrow();
        assertThat(open.getRevokedAt()).isNull();
        assertThat(open.getRevokeReason()).isNull();
        assertThat(open.getExpiresAt()).isEqualTo(session.getExpiresAt());
        assertThat(open.getSessionExpiresAt()).isEqualTo(session.getSessionExpiresAt());
        assertThat(open.getSessionDeletedAt()).isNull();
        assertThat(open.getUserDeletedAt()).isNull();
        assertThat(tokens.findSessionStatus(session.getId(), other.getId())).isEmpty();

        // Baja de la cuenta con la sesion cerrada como ACCOUNT_DISABLED por un ADMIN (D-20).
        Long adminId = newUser(Role.ADMIN).getId();
        tx.executeWithoutResult(s -> {
            users.findById(user.getId()).orElseThrow().softDelete(clock);
            tokens.findOpenByUserIdForUpdate(user.getId()).orElseThrow()
                    .revoke(SessionRevokeReason.ACCOUNT_DISABLED, now(), adminId);
        });

        SessionStatusView disabled = tokens.findSessionStatus(session.getId(), user.getId()).orElseThrow();
        assertThat(disabled.getUserDeletedAt()).isNotNull();
        assertThat(disabled.getRevokedAt()).isNotNull();
        assertThat(disabled.getRevokeReason()).isEqualTo(SessionRevokeReason.ACCOUNT_DISABLED);
        assertThat(jdbc.queryForObject("SELECT revoked_by FROM refresh_tokens WHERE id = ?", Long.class,
                session.getId())).isEqualTo(adminId);
    }

    @Test
    void lockingASessionDoesNotLockItsUserRow() throws Exception {
        User user = newUser(Role.ESTUDIANTE);
        byte[] hash = randomHash();
        Long id = tokens.saveAndFlush(RefreshToken.open(user, hash, now(), REFRESH_TTL, STUDENT_LIFETIME)).getId();

        tx.executeWithoutResult(s -> {
            tokens.findByTokenHashForUpdate(hash).orElseThrow();
            // Otra conexion: la fila de users sigue libre (orden users -> refresh_tokens) y la de la sesion no.
            CompletableFuture<Void> other = CompletableFuture.runAsync(() -> tx.executeWithoutResult(o -> {
                jdbc.queryForObject("SELECT id FROM users WHERE id = ? FOR UPDATE NOWAIT", Long.class, user.getId());
                assertThatThrownBy(() -> jdbc.queryForObject(
                        "SELECT id FROM refresh_tokens WHERE id = ? FOR UPDATE NOWAIT", Long.class, id))
                        .isInstanceOf(DataAccessException.class);
            }));
            other.join();
        });
    }

    // ---------------------------------------------------------------- borrado logico

    @Test
    void removingTheEntityIsALogicalDeleteThatFreesTheSingleSessionSlot() {
        User user = newUser(Role.ESTUDIANTE);
        byte[] hash = randomHash();
        Long id = tokens.saveAndFlush(RefreshToken.open(user, hash, now(), REFRESH_TTL, STUDENT_LIFETIME)).getId();

        // Red de seguridad de @SQLDelete: aun si alguien elimina la entidad, la fila se conserva.
        tx.executeWithoutResult(s -> em.remove(em.find(RefreshToken.class, id)));

        Map<String, Object> row = jdbc.queryForMap(
                "SELECT deleted_at, active_user_id, revoked_at FROM refresh_tokens WHERE id = ?", id);
        assertThat(row.get("deleted_at")).isNotNull();
        assertThat(row.get("active_user_id")).isNull();
        assertThat(row.get("revoked_at")).isNull();
        // Las consultas de los flujos no ven la fila con baja logica ...
        tx.executeWithoutResult(s -> assertThat(tokens.findByTokenHashForUpdate(hash)).isEmpty());
        assertThat(tokens.findOpenByUserId(user.getId())).isEmpty();
        // ... la comprobacion por peticion la ve como borrada (sin @SQLRestriction, ADR R-7) ...
        assertThat(tokens.findSessionStatus(id, user.getId())).get()
                .extracting(SessionStatusView::getSessionDeletedAt).isNotNull();
        // ... y el usuario puede abrir otra sesion: la fila borrada no ocupa uk_refresh_tokens_active_user.
        tokens.saveAndFlush(open(user, now()));
    }

    // ---------------------------------------------------------------- utilidades

    private LocalDateTime now() {
        return LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS);
    }

    private User newUser(Role role) {
        String email = "rt" + UUID.randomUUID().toString().replace("-", "") + "@institucion.edu";
        return users.saveAndFlush(User.provision("Sesion " + role, email, HASH, role));
    }

    private static RefreshToken open(User user, LocalDateTime now) {
        return RefreshToken.open(user, randomHash(), now, REFRESH_TTL, STUDENT_LIFETIME);
    }

    private static byte[] randomHash() {
        byte[] hash = new byte[RefreshToken.TOKEN_HASH_LENGTH];
        RANDOM.nextBytes(hash);
        return hash;
    }

    private Long activeUserIdOf(Long id) {
        return jdbc.queryForObject("SELECT active_user_id FROM refresh_tokens WHERE id = ?", Long.class, id);
    }

    private static Object readUserField(RefreshToken token) {
        try {
            var field = RefreshToken.class.getDeclaredField("user");
            field.setAccessible(true);
            return field.get(token);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private void insertRaw(Row r) {
        jdbc.update("INSERT INTO refresh_tokens (user_id, token_hash, previous_token_hash, rotation_count, "
                        + "expires_at, session_expires_at, last_rotated_at, revoked_at, revoke_reason, revoked_by, "
                        + "created_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                r.userId, r.tokenHash, r.previousHash, r.rotationCount, r.expiresAt, r.sessionExpiresAt,
                r.lastRotatedAt, r.revokedAt, r.revokeReason, r.revokedBy, r.createdAt);
    }

    /**
     * MySQL informa una violacion de CHECK con el error 3819 y SQLState HY000, que Spring no clasifica como
     * {@code DataIntegrityViolationException} sino como {@code UncategorizedSQLException}; por eso se espera
     * {@link DataAccessException} y el nombre de la restriccion.
     */
    private void assertViolates(Row row, String constraint) {
        assertThatThrownBy(() -> insertRaw(row))
                .isInstanceOf(DataAccessException.class)
                .hasMessageContaining("3819")
                .hasMessageContaining(constraint);
    }

    /** Fila cruda para probar los CHECK; por defecto, una sesion cerrada con LOGOUT (no ocupa la sesion unica). */
    private static final class Row {
        Long userId;
        byte[] tokenHash = randomHash();
        byte[] previousHash;
        int rotationCount;
        LocalDateTime createdAt;
        LocalDateTime expiresAt;
        LocalDateTime sessionExpiresAt;
        LocalDateTime lastRotatedAt;
        LocalDateTime revokedAt;
        String revokeReason;
        Long revokedBy;

        static Row valid(Long userId, LocalDateTime now) {
            Row r = new Row();
            r.userId = userId;
            r.createdAt = now;
            r.sessionExpiresAt = now.plus(STUDENT_LIFETIME);
            r.expiresAt = now.plus(REFRESH_TTL);
            r.revokedAt = now;
            r.revokeReason = "LOGOUT";
            return r;
        }

        Row revoked(LocalDateTime at, String reason, Long by) {
            this.revokedAt = at;
            this.revokeReason = reason;
            this.revokedBy = by;
            return this;
        }
    }

    private static void assertColumn(Map<String, Map<String, Object>> columns, String name, String type,
            String nullable) {
        assertThat(columns).containsKey(name);
        assertThat(columns.get(name).get("COLUMN_TYPE")).as(name + " type").isEqualTo(type);
        assertThat(columns.get(name).get("IS_NULLABLE")).as(name + " nullable").isEqualTo(nullable);
    }
}
