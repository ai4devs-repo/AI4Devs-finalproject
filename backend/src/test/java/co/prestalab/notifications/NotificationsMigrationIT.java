package co.prestalab.notifications;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import co.prestalab.support.AbstractMySqlIT;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.test.context.ActiveProfiles;

/**
 * PLAB-63: migracion V6__notifications.sql contra MySQL 8 real. Cubre el esquema (columnas, indices y llaves foraneas),
 * los 4 tipos de alerta, la idempotencia por destinatario, prestamo y tipo, y el plan de las consultas de la bandeja.
 *
 * <p>Base compartida y sin borrar datos: cada prueba crea sus propios usuarios y prestamos, con fechas fijas en 2031.
 */
@SpringBootTest
@ActiveProfiles("dev")
class NotificationsMigrationIT extends AbstractMySqlIT {

    private static final List<String> TYPES =
            List.of("PRESTAMO_VENCIDO", "PROXIMO_A_VENCER", "NO_RECOGIDO", "SIN_RESOLVER_A_TIEMPO");

    private static final LocalDateTime CREATED = LocalDateTime.of(2031, 3, 10, 10, 0);

    @Autowired
    private JdbcTemplate jdbc;

    private long student;
    private long loan;

    @BeforeEach
    void createLoan() {
        student = user("ESTUDIANTE");
        loan = loan(student);
    }

    // ---------------------------------------------------------------- esquema

    @Test
    void flywayAppliedV6() {
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM flyway_schema_history WHERE version = '6' "
                + "AND script = 'V6__notifications.sql' AND success = 1", Integer.class)).isEqualTo(1);
    }

    @Test
    void tableIsInnoDbWithUtf8mb4AccentAndCaseInsensitiveCollation() {
        assertThat(jdbc.queryForObject("SELECT CONCAT(ENGINE, ':', TABLE_COLLATION) FROM information_schema.TABLES "
                + "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'notifications'", String.class))
                .isEqualTo("InnoDB:utf8mb4_0900_ai_ci");
    }

    @Test
    void columnsMatchTheDataModel() {
        Map<String, Map<String, Object>> columns = new HashMap<>();
        jdbc.queryForList("SELECT COLUMN_NAME, COLUMN_TYPE, IS_NULLABLE, COLUMN_DEFAULT, EXTRA "
                        + "FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() "
                        + "AND TABLE_NAME = 'notifications'")
                .forEach(row -> columns.put((String) row.get("COLUMN_NAME"), row));

        assertThat(columns).hasSize(9);
        assertColumn(columns, "id", "bigint", "NO");
        assertThat(columns.get("id").get("EXTRA")).isEqualTo("auto_increment");
        assertColumn(columns, "recipient_id", "bigint", "NO");
        assertColumn(columns, "loan_id", "bigint", "NO");
        assertColumn(columns, "notification_type",
                "enum('PRESTAMO_VENCIDO','PROXIMO_A_VENCER','NO_RECOGIDO','SIN_RESOLVER_A_TIEMPO')", "NO");
        assertThat(columns.get("notification_type").get("COLUMN_DEFAULT")).isNull();
        assertColumn(columns, "read_at", "datetime", "YES");
        assertColumn(columns, "closed_at", "datetime", "YES");
        assertColumn(columns, "created_at", "datetime", "NO");
        assertThat(columns.get("created_at").get("COLUMN_DEFAULT")).isEqualTo("CURRENT_TIMESTAMP");
        assertColumn(columns, "updated_at", "datetime", "YES");
        assertThat((String) columns.get("updated_at").get("EXTRA")).containsIgnoringCase("on update CURRENT_TIMESTAMP");
        assertColumn(columns, "deleted_at", "datetime", "YES");
    }

    @Test
    void indexesMatchTheDataModel() {
        assertThat(jdbc.queryForList("SELECT CONCAT(INDEX_NAME, ':', NON_UNIQUE, ':', SEQ_IN_INDEX, ':', COLUMN_NAME) "
                        + "FROM information_schema.STATISTICS WHERE TABLE_SCHEMA = DATABASE() "
                        + "AND TABLE_NAME = 'notifications' ORDER BY INDEX_NAME, SEQ_IN_INDEX", String.class))
                .containsExactlyInAnyOrder(
                        "PRIMARY:0:1:id",
                        "uk_notifications_recipient_loan_type:0:1:recipient_id",
                        "uk_notifications_recipient_loan_type:0:2:loan_id",
                        "uk_notifications_recipient_loan_type:0:3:notification_type",
                        "idx_notifications_recipient_open:1:1:recipient_id",
                        "idx_notifications_recipient_open:1:2:closed_at",
                        "idx_notifications_recipient_open:1:3:read_at",
                        "idx_notifications_recipient_open:1:4:created_at",
                        "idx_notifications_loan_type:1:1:loan_id",
                        "idx_notifications_loan_type:1:2:notification_type");
    }

    @Test
    void foreignKeysAreRestrictAndPointToUsersAndLoans() {
        assertThat(jdbc.queryForList("SELECT CONCAT(rc.CONSTRAINT_NAME, ':', kcu.COLUMN_NAME, '->', "
                + "rc.REFERENCED_TABLE_NAME, '.', kcu.REFERENCED_COLUMN_NAME, ':', rc.UPDATE_RULE, ':', rc.DELETE_RULE) "
                + "FROM information_schema.REFERENTIAL_CONSTRAINTS rc "
                + "JOIN information_schema.KEY_COLUMN_USAGE kcu ON kcu.CONSTRAINT_SCHEMA = rc.CONSTRAINT_SCHEMA "
                + "AND kcu.CONSTRAINT_NAME = rc.CONSTRAINT_NAME "
                + "WHERE rc.CONSTRAINT_SCHEMA = DATABASE() AND rc.TABLE_NAME = 'notifications'", String.class))
                .containsExactlyInAnyOrder(
                        "fk_notifications_recipient:recipient_id->users.id:RESTRICT:RESTRICT",
                        "fk_notifications_loan:loan_id->loans.id:RESTRICT:RESTRICT");
    }

    // ---------------------------------------------------------------- tipos, unico y llaves foraneas

    @Test
    void theFourTypesAreRepresentableAndStartUnreadAndOpen() {
        for (String type : TYPES) {
            long id = insertNotification(student, loan, type);
            assertThat(jdbc.queryForMap("SELECT notification_type, read_at, closed_at, updated_at, deleted_at "
                    + "FROM notifications WHERE id = ?", id))
                    .containsEntry("notification_type", type).containsEntry("read_at", null)
                    .containsEntry("closed_at", null).containsEntry("updated_at", null)
                    .containsEntry("deleted_at", null);
        }
    }

    @Test
    void unknownOrMissingTypesAreRejected() {
        for (String unknown : new String[] {"EQUIPO_DADO_DE_BAJA", "", null}) {
            assertThatThrownBy(() -> insertNotification(student, loan, unknown)).as("[" + unknown + "]")
                    .isInstanceOf(DataAccessException.class).hasMessageContaining("notification_type");
        }
    }

    @Test
    void oneRowPerRecipientLoanAndTypeIncludingSoftDeletedRows() {
        long id = insertNotification(student, loan, "NO_RECOGIDO");
        assertThatThrownBy(() -> insertNotification(student, loan, "NO_RECOGIDO"))
                .isInstanceOf(DuplicateKeyException.class)
                .hasMessageContaining("uk_notifications_recipient_loan_type");

        // Cambiar cualquiera de las tres columnas si se admite.
        insertNotification(user("ENCARGADO"), loan, "NO_RECOGIDO");
        insertNotification(student, loan(student), "NO_RECOGIDO");
        insertNotification(student, loan, "SIN_RESOLVER_A_TIEMPO");

        jdbc.update("UPDATE notifications SET deleted_at = ? WHERE id = ?", CREATED.plusDays(1), id);
        assertThatThrownBy(() -> insertNotification(student, loan, "NO_RECOGIDO"))
                .isInstanceOf(DuplicateKeyException.class);
    }

    @Test
    void theIdempotentInsertKeepsTheExistingRowUntouched() {
        // Forma de insercion prevista en el plan (2.2): repetir el evento conserva la fila, su lectura y su auditoria.
        String upsert = "INSERT INTO notifications (recipient_id, loan_id, notification_type, created_at) "
                + "VALUES (?, ?, 'NO_RECOGIDO', ?) ON DUPLICATE KEY UPDATE id = id";
        jdbc.update(upsert, student, loan, CREATED);
        String read = "SELECT * FROM notifications WHERE recipient_id = ? AND loan_id = ?";
        jdbc.update("UPDATE notifications SET read_at = ?, updated_at = ? WHERE recipient_id = ? AND loan_id = ?",
                CREATED.plusHours(1), CREATED.plusHours(1), student, loan);
        Map<String, Object> before = jdbc.queryForMap(read, student, loan);

        jdbc.update(upsert, student, loan, CREATED.plusDays(1));

        assertThat(jdbc.queryForList(read, student, loan)).containsExactly(before);
        // A diferencia de INSERT IGNORE, no oculta una llave foranea invalida.
        assertThatThrownBy(() -> jdbc.update(upsert, student, Long.MAX_VALUE, CREATED))
                .isInstanceOf(DataAccessException.class).hasMessageContaining("fk_notifications_loan");
    }

    @Test
    void recipientAndLoanMustExist() {
        assertThatThrownBy(() -> insertNotification(Long.MAX_VALUE, loan, "NO_RECOGIDO"))
                .isInstanceOf(DataAccessException.class).hasMessageContaining("fk_notifications_recipient");
        assertThatThrownBy(() -> insertNotification(student, Long.MAX_VALUE, "NO_RECOGIDO"))
                .isInstanceOf(DataAccessException.class).hasMessageContaining("fk_notifications_loan");
    }

    // ---------------------------------------------------------------- plan de ejecucion

    @Test
    void mailboxQueriesUseTheirIndexes() {
        DriverManagerDataSource isolated = isolatedDatabase("it_notifications_plans");
        Flyway.configure().dataSource(isolated).locations("classpath:db/migration").load().migrate();
        JdbcTemplate plans = new JdbcTemplate(isolated);
        seedVolume(plans);
        plans.execute("ANALYZE TABLE users, loans, notifications");
        long staff = plans.queryForObject("SELECT MIN(id) FROM users WHERE role = 'ENCARGADO'", Long.class);
        String open = " FROM notifications WHERE recipient_id = " + staff + " AND closed_at IS NULL ";

        // Solo no leidas: las tres igualdades (8 + 6 + 6 bytes) entran por el indice, que ya da el orden.
        Map<String, Object> unread = explain(plans, "SELECT *" + open
                + "AND read_at IS NULL AND deleted_at IS NULL ORDER BY created_at DESC LIMIT 20");
        assertUsesMailboxIndex(unread, "20");
        assertThat(String.valueOf(unread.get("Extra"))).doesNotContain("filesort");

        // Contador de la campana.
        assertUsesMailboxIndex(explain(plans, "SELECT COUNT(*)" + open + "AND read_at IS NULL AND deleted_at IS NULL"),
                "20");

        // Leidas y no leidas: usa recipient_id y closed_at (8 + 6). read_at queda antes que created_at en el indice,
        // asi que MySQL ordena en memoria las alertas abiertas del destinatario.
        Map<String, Object> all = explain(plans, "SELECT *" + open
                + "AND deleted_at IS NULL ORDER BY created_at DESC LIMIT 20");
        assertUsesMailboxIndex(all, "14");
        assertThat(String.valueOf(all.get("Extra"))).contains("filesort");

        // Cierre automatico por prestamo y tipo (SH-02 y SH-06).
        long aLoan = plans.queryForObject("SELECT MIN(id) FROM loans", Long.class);
        assertThat(explain(plans, "SELECT id FROM notifications WHERE loan_id = " + aLoan
                + " AND notification_type = 'NO_RECOGIDO' AND closed_at IS NULL"))
                .containsEntry("key", "idx_notifications_loan_type").containsEntry("type", "ref");
    }

    // ---------------------------------------------------------------- utilidades

    private static Map<String, Object> explain(JdbcTemplate plans, String sql) {
        List<Map<String, Object>> plan = plans.queryForList("EXPLAIN " + sql);
        assertThat(plan).hasSize(1);
        return plan.get(0);
    }

    private static void assertUsesMailboxIndex(Map<String, Object> plan, String keyLength) {
        assertThat(plan).containsEntry("key", "idx_notifications_recipient_open").containsEntry("type", "ref");
        assertThat(String.valueOf(plan.get("key_len"))).isEqualTo(keyLength);
    }

    private long insertNotification(long recipientId, long loanId, String type) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("recipient_id", recipientId);
        row.put("loan_id", loanId);
        row.put("notification_type", type);
        row.put("created_at", CREATED);
        return insert("notifications", row);
    }

    private long loan(long studentId) {
        LocalDate start = CREATED.toLocalDate();
        return insert("loans", Map.of("student_id", studentId, "start_date", start, "end_date", start.plusDays(2)));
    }

    private long user(String role) {
        String email = "it." + UUID.randomUUID().toString().replace("-", "") + "@institucion.edu";
        return insert("users", Map.of("full_name", "Cuenta " + role, "email", email, "password_hash", "x",
                "role", role));
    }

    private long insert(String table, Map<String, Object> values) {
        List<String> names = new ArrayList<>(values.keySet());
        String sql = "INSERT INTO " + table + " (" + String.join(", ", names) + ") VALUES ("
                + names.stream().map(n -> "?").collect(Collectors.joining(", ")) + ")";
        KeyHolder key = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            PreparedStatement ps = connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS);
            for (int i = 0; i < names.size(); i++) {
                ps.setObject(i + 1, values.get(names.get(i)));
            }
            return ps;
        }, key);
        return key.getKey().longValue();
    }

    private static void assertColumn(Map<String, Map<String, Object>> columns, String name, String type,
            String nullable) {
        assertThat(columns).containsKey(name);
        assertThat(columns.get(name).get("COLUMN_TYPE")).as(name + " type").isEqualTo(type);
        assertThat(columns.get(name).get("IS_NULLABLE")).as(name + " nullable").isEqualTo(nullable);
    }

    /**
     * Volumen para que el optimizador elija como en produccion: 60 estudiantes, 5 encargados, 3 000 prestamos y 18 000
     * alertas (titular y 5 encargados por prestamo), con 2 de cada 3 leidas y 1 de cada 4 cerradas.
     */
    private static void seedVolume(JdbcTemplate plans) {
        plans.update("""
                INSERT INTO users (full_name, email, password_hash, role)
                WITH RECURSIVE seq (n) AS (SELECT 1 UNION ALL SELECT n + 1 FROM seq WHERE n < 65)
                SELECT CONCAT('Cuenta ', n), CONCAT('alert', n, '@institucion.edu'), 'x',
                       IF(n > 60, 'ENCARGADO', 'ESTUDIANTE')
                FROM seq
                """);
        // 3 000 filas como 50 x 60 (cada CTE recursiva queda bajo cte_max_recursion_depth = 1000).
        plans.update("""
                INSERT INTO loans (student_id, start_date, end_date)
                WITH RECURSIVE a (i) AS (SELECT 0 UNION ALL SELECT i + 1 FROM a WHERE i < 49),
                     b (j) AS (SELECT 0 UNION ALL SELECT j + 1 FROM b WHERE j < 59)
                SELECT (SELECT MIN(id) FROM users WHERE role = 'ESTUDIANTE') + j,
                       DATE '2031-01-01' + INTERVAL (i * 7) DAY, DATE '2031-01-01' + INTERVAL (i * 7 + 2) DAY
                FROM a CROSS JOIN b
                """);
        plans.update("""
                INSERT INTO notifications (recipient_id, loan_id, notification_type, created_at, read_at, closed_at)
                SELECT u.id, l.id, 'NO_RECOGIDO', TIMESTAMP(l.start_date, '10:00:00') + INTERVAL l.id SECOND,
                       IF((l.id + u.id) % 3 = 0, NULL, TIMESTAMP(l.start_date, '16:00:00')),
                       IF(l.id % 4 = 0, TIMESTAMP(l.end_date, '16:00:00'), NULL)
                FROM loans l JOIN users u ON u.id = l.student_id OR u.role = 'ENCARGADO'
                """);
        assertThat(plans.queryForObject("SELECT COUNT(*) FROM notifications", Integer.class)).isEqualTo(18000);
    }
}
