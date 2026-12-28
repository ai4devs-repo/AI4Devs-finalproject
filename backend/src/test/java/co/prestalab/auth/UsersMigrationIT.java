package co.prestalab.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import co.prestalab.auth.entity.User;
import co.prestalab.auth.repository.UserRepository;
import co.prestalab.shared.security.Role;
import co.prestalab.support.AbstractMySqlIT;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * PLAB-44: migracion V1__users.sql contra MySQL 8 real (Flyway + ddl-auto=validate) y mapeo de {@link User}.
 * El contenedor es compartido y nunca se borran datos: cada prueba usa correos unicos.
 */
@SpringBootTest
@ActiveProfiles("dev")
class UsersMigrationIT extends AbstractMySqlIT {

    private static final String HASH = "$2a$10$abcdefghijklmnopqrstuuJ7d0O7q7JcQ0vF1m8m8m8m8m8m8m8m8";

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private UserRepository users;

    @Autowired
    private TransactionTemplate tx;

    @Autowired
    private Clock clock;

    @PersistenceContext
    private EntityManager em;

    private static String uniqueEmail() {
        return "u" + UUID.randomUUID().toString().replace("-", "") + "@institucion.edu";
    }

    @Test
    void flywayAppliedV1Successfully() {
        Integer applied = jdbc.queryForObject(
                "SELECT COUNT(*) FROM flyway_schema_history WHERE version = '1' AND script = 'V1__users.sql' "
                        + "AND success = 1", Integer.class);
        assertThat(applied).isEqualTo(1);
    }

    @Test
    void tableIsInnoDbWithUtf8mb4AccentAndCaseInsensitiveCollation() {
        Map<String, Object> table = jdbc.queryForMap(
                "SELECT ENGINE, TABLE_COLLATION FROM information_schema.TABLES "
                        + "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'users'");
        assertThat(table.get("ENGINE")).isEqualTo("InnoDB");
        assertThat(table.get("TABLE_COLLATION")).isEqualTo("utf8mb4_0900_ai_ci");
    }

    @Test
    void columnsMatchTheDataModel() {
        Map<String, Map<String, Object>> columns = new java.util.HashMap<>();
        jdbc.queryForList("SELECT COLUMN_NAME, COLUMN_TYPE, IS_NULLABLE, COLUMN_DEFAULT, EXTRA "
                        + "FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'users'")
                .forEach(row -> columns.put((String) row.get("COLUMN_NAME"), row));

        assertColumn(columns, "id", "bigint", "NO");
        assertThat(columns.get("id").get("EXTRA")).isEqualTo("auto_increment");
        assertColumn(columns, "full_name", "varchar(120)", "NO");
        assertColumn(columns, "email", "varchar(150)", "NO");
        assertColumn(columns, "password_hash", "varchar(100)", "NO");
        assertColumn(columns, "role", "enum('ESTUDIANTE','ENCARGADO','ADMIN')", "NO");
        assertThat(columns.get("role").get("COLUMN_DEFAULT")).isEqualTo("ESTUDIANTE");
        assertColumn(columns, "created_at", "datetime", "NO");
        assertThat(columns.get("created_at").get("COLUMN_DEFAULT")).isEqualTo("CURRENT_TIMESTAMP");
        assertColumn(columns, "updated_at", "datetime", "YES");
        assertThat((String) columns.get("updated_at").get("EXTRA")).containsIgnoringCase("on update CURRENT_TIMESTAMP");
        assertColumn(columns, "deleted_at", "datetime", "YES");
    }

    @Test
    void uniqueEmailAndRoleIndexExist() {
        List<Map<String, Object>> index = jdbc.queryForList(
                "SELECT INDEX_NAME, NON_UNIQUE, SEQ_IN_INDEX, COLUMN_NAME FROM information_schema.STATISTICS "
                        + "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'users' "
                        + "AND INDEX_NAME IN ('uk_users_email', 'idx_users_role_deleted_at') "
                        + "ORDER BY INDEX_NAME, SEQ_IN_INDEX");

        assertThat(index).extracting(r -> r.get("INDEX_NAME") + ":" + r.get("NON_UNIQUE") + ":"
                        + r.get("SEQ_IN_INDEX") + ":" + r.get("COLUMN_NAME"))
                .containsExactly(
                        "idx_users_role_deleted_at:1:1:role",
                        "idx_users_role_deleted_at:1:2:deleted_at",
                        "uk_users_email:0:1:email");
    }

    @Test
    void persistsAStudentWithAuditColumnsFromTheApplicationClock() {
        String email = uniqueEmail();
        LocalDateTime before = LocalDateTime.now(clock).withNano(0).minusSeconds(1);

        User saved = users.saveAndFlush(User.registerStudent("Ana Pérez", email.toUpperCase(), HASH));

        Map<String, Object> row = jdbc.queryForMap(
                "SELECT email, full_name, password_hash, role, created_at, updated_at, deleted_at FROM users WHERE id = ?",
                saved.getId());
        assertThat(row.get("email")).isEqualTo(email);
        assertThat(row.get("full_name")).isEqualTo("Ana Pérez");
        assertThat(row.get("password_hash")).isEqualTo(HASH);
        assertThat(row.get("role")).isEqualTo("ESTUDIANTE");
        assertThat((LocalDateTime) row.get("created_at")).isAfterOrEqualTo(before);
        assertThat(row.get("updated_at")).isNotNull();
        assertThat(row.get("deleted_at")).isNull();

        assertThat(users.existsByEmail(email)).isTrue();
        assertThat(users.findByEmailAndDeletedAtIsNull(email)).get()
                .extracting(User::getId, User::getRole).containsExactly(saved.getId(), Role.ESTUDIANTE);
    }

    @Test
    void emailIsUniqueIgnoringCase() {
        String email = uniqueEmail();
        insertRaw(email, "ESTUDIANTE");

        assertThatThrownBy(() -> insertRaw(email.toUpperCase(), "ESTUDIANTE"))
                .isInstanceOf(DuplicateKeyException.class)
                .hasMessageContaining("uk_users_email");
    }

    @Test
    void entityLevelDuplicateIsRejectedByTheDatabase() {
        String email = uniqueEmail();
        users.saveAndFlush(User.registerStudent("Ana", email, HASH));

        assertThatThrownBy(() -> users.saveAndFlush(User.registerStudent("Otra Ana", email, HASH)))
                .isInstanceOf(DataAccessException.class)
                .hasMessageContaining("uk_users_email");
    }

    @Test
    void roleDefaultsToEstudianteAndOnlyAcceptsTheThreeRoles() {
        String email = uniqueEmail();
        jdbc.update("INSERT INTO users (full_name, email, password_hash) VALUES ('Sin rol', ?, ?)", email, HASH);
        assertThat(jdbc.queryForObject("SELECT role FROM users WHERE email = ?", String.class, email))
                .isEqualTo("ESTUDIANTE");

        assertThatThrownBy(() -> insertRaw(uniqueEmail(), "SUPERADMIN"))
                .isInstanceOf(DataAccessException.class)
                .hasMessageContaining("role");
    }

    @Test
    void blankRequiredTextIsRejectedByChecks() {
        assertThatThrownBy(() -> jdbc.update(
                "INSERT INTO users (full_name, email, password_hash) VALUES ('   ', ?, ?)", uniqueEmail(), HASH))
                .isInstanceOf(DataAccessException.class)
                .hasMessageContaining("chk_users_full_name_not_blank");
        assertThatThrownBy(() -> jdbc.update(
                "INSERT INTO users (full_name, email, password_hash) VALUES ('Ana', ' ', ?)", HASH))
                .isInstanceOf(DataAccessException.class)
                .hasMessageContaining("chk_users_email_not_blank");
        assertThatThrownBy(() -> jdbc.update(
                "INSERT INTO users (full_name, email, password_hash) VALUES ('Ana', ?, '')", uniqueEmail()))
                .isInstanceOf(DataAccessException.class)
                .hasMessageContaining("chk_users_password_hash_not_blank");
    }

    @Test
    void softDeletedAccountKeepsTheRowAndTheEmailButIsNotActive() {
        String email = uniqueEmail();
        Long id = users.saveAndFlush(User.provision("Encargado", email, HASH, Role.ENCARGADO)).getId();

        tx.executeWithoutResult(s -> users.findById(id).orElseThrow().softDelete(clock));

        assertThat(users.findByIdAndDeletedAtIsNull(id)).isEmpty();
        assertThat(users.findByEmailAndDeletedAtIsNull(email)).isEmpty();
        // Sin @SQLRestriction (ADR R-7): la cuenta dada de baja sigue visible por id para el historial.
        assertThat(users.findById(id)).get().extracting(User::isActive).isEqualTo(false);
        // El correo sigue ocupado (RN-01a.2).
        assertThat(users.existsByEmail(email)).isTrue();
        assertThatThrownBy(() -> insertRaw(email, "ESTUDIANTE")).isInstanceOf(DuplicateKeyException.class);
    }

    @Test
    void removingTheEntityBecomesALogicalDeleteNeverAPhysicalOne() {
        String email = uniqueEmail();
        Long id = users.saveAndFlush(User.registerStudent("Ana", email, HASH)).getId();

        // Red de seguridad de @SQLDelete: aun si alguien elimina la entidad, la fila se conserva.
        tx.executeWithoutResult(s -> em.remove(em.find(User.class, id)));

        Map<String, Object> row = jdbc.queryForMap("SELECT id, deleted_at FROM users WHERE id = ?", id);
        assertThat(row.get("deleted_at")).isNotNull();
        assertThat(users.findByIdAndDeletedAtIsNull(id)).isEmpty();
    }

    private void insertRaw(String email, String role) {
        jdbc.update("INSERT INTO users (full_name, email, password_hash, role) VALUES ('Prueba', ?, ?, ?)",
                email, HASH, role);
    }

    private static void assertColumn(Map<String, Map<String, Object>> columns, String name, String type,
            String nullable) {
        assertThat(columns).containsKey(name);
        assertThat(columns.get(name).get("COLUMN_TYPE")).as(name + " type").isEqualTo(type);
        assertThat(columns.get(name).get("IS_NULLABLE")).as(name + " nullable").isEqualTo(nullable);
    }
}
