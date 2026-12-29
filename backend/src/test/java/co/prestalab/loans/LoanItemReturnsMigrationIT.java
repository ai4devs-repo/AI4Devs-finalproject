package co.prestalab.loans;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import co.prestalab.loans.domain.ReturnCondition;
import co.prestalab.loans.entity.LoanItem;
import co.prestalab.loans.entity.LoanItemReturn;
import co.prestalab.loans.repository.LoanItemReturnRepository;
import co.prestalab.support.AbstractMySqlIT;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.flywaydb.core.Flyway;
import org.hibernate.Hibernate;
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
import org.springframework.transaction.support.TransactionTemplate;

/**
 * PLAB-78: migracion V5__loan_item_returns.sql contra MySQL 8 real (Flyway + ddl-auto=validate). Cubre el esquema
 * (columnas, indice unico, llave foranea y CHECK), que la columna admite ya los 4 estados de PA-6 aunque el enum de Java
 * tenga solo BUENO y CON_DESPERFECTOS (A-10, P-E2-6), que los CHECK rechazan cada regla de una sola fila, el mapeo JPA
 * de {@link LoanItemReturn} con su repositorio y el plan de la lectura en bloque. PLAB-79 la amplia con el caso de uso.
 *
 * <p>Base compartida y sin borrar datos: cada prueba crea sus propios usuarios, equipos, prestamos e items. Las fechas
 * estan en 2031 y son fijas, porque ningun CHECK depende de "hoy".
 */
@SpringBootTest
@ActiveProfiles("dev")
class LoanItemReturnsMigrationIT extends AbstractMySqlIT {

    private static final List<String> CONDITIONS = List.of("BUENO", "CON_DESPERFECTOS", "DANADO", "PERDIDO");

    /** Dia de inicio de los prestamos de prueba. */
    private static final LocalDate D = LocalDate.of(2031, 3, 10);

    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private TransactionTemplate tx;
    @Autowired
    private LoanItemReturnRepository returns;
    @PersistenceContext
    private EntityManager em;

    private long student;
    private long staff;

    @BeforeEach
    void createActors() {
        student = user("ESTUDIANTE");
        staff = user("ENCARGADO");
    }

    // ---------------------------------------------------------------- esquema

    @Test
    void flywayAppliedV5() {
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM flyway_schema_history WHERE version = '5' "
                + "AND script = 'V5__loan_item_returns.sql' AND success = 1", Integer.class)).isEqualTo(1);
    }

    @Test
    void tableIsInnoDbWithUtf8mb4AccentAndCaseInsensitiveCollation() {
        assertThat(jdbc.queryForObject("SELECT CONCAT(ENGINE, ':', TABLE_COLLATION) FROM information_schema.TABLES "
                + "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'loan_item_returns'", String.class))
                .isEqualTo("InnoDB:utf8mb4_0900_ai_ci");
    }

    @Test
    void columnsMatchTheDataModel() {
        Map<String, Map<String, Object>> columns = new HashMap<>();
        jdbc.queryForList("SELECT COLUMN_NAME, COLUMN_TYPE, IS_NULLABLE, COLUMN_DEFAULT, EXTRA "
                        + "FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() "
                        + "AND TABLE_NAME = 'loan_item_returns'")
                .forEach(row -> columns.put((String) row.get("COLUMN_NAME"), row));

        assertThat(columns).hasSize(8);
        assertColumn(columns, "id", "bigint", "NO");
        assertThat(columns.get("id").get("EXTRA")).isEqualTo("auto_increment");
        assertColumn(columns, "loan_item_id", "bigint", "NO");
        // Los 4 estados de PA-6 desde V5 (A-10): PLAB-22 no necesita ALTER.
        assertColumn(columns, "item_condition", "enum('BUENO','CON_DESPERFECTOS','DANADO','PERDIDO')", "NO");
        assertThat(columns.get("item_condition").get("COLUMN_DEFAULT")).isNull();
        assertColumn(columns, "quantity", "int", "NO");
        assertColumn(columns, "notes", "varchar(500)", "YES");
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
                        + "AND TABLE_NAME = 'loan_item_returns' ORDER BY INDEX_NAME, SEQ_IN_INDEX", String.class))
                .containsExactlyInAnyOrder(
                        "PRIMARY:0:1:id",
                        "uk_loan_item_returns_item_condition:0:1:loan_item_id",
                        "uk_loan_item_returns_item_condition:0:2:item_condition");
    }

    @Test
    void foreignKeyIsRestrictAndPointsToLoanItems() {
        assertThat(jdbc.queryForList("SELECT CONCAT(rc.CONSTRAINT_NAME, ':', kcu.COLUMN_NAME, '->', "
                + "rc.REFERENCED_TABLE_NAME, '.', kcu.REFERENCED_COLUMN_NAME, ':', rc.UPDATE_RULE, ':', rc.DELETE_RULE) "
                + "FROM information_schema.REFERENTIAL_CONSTRAINTS rc "
                + "JOIN information_schema.KEY_COLUMN_USAGE kcu ON kcu.CONSTRAINT_SCHEMA = rc.CONSTRAINT_SCHEMA "
                + "AND kcu.CONSTRAINT_NAME = rc.CONSTRAINT_NAME "
                + "WHERE rc.CONSTRAINT_SCHEMA = DATABASE() AND rc.TABLE_NAME = 'loan_item_returns'", String.class))
                .containsExactly("fk_loan_item_returns_loan_item:loan_item_id->loan_items.id:RESTRICT:RESTRICT");
    }

    @Test
    void checkConstraintsExist() {
        assertThat(jdbc.queryForList("SELECT CONSTRAINT_NAME FROM information_schema.TABLE_CONSTRAINTS "
                        + "WHERE CONSTRAINT_SCHEMA = DATABASE() AND TABLE_NAME = 'loan_item_returns' "
                        + "AND CONSTRAINT_TYPE = 'CHECK' ORDER BY CONSTRAINT_NAME", String.class))
                .containsExactly("chk_loan_item_returns_notes", "chk_loan_item_returns_quantity");
    }

    // ---------------------------------------------------------------- estados representables

    @Test
    void theFourConditionsOfPa6AreRepresentableAndSortByEnumPosition() {
        long item = newItem(4);
        // Orden de insercion distinto del orden del ENUM.
        insertReturn(item, "PERDIDO", 1, "No regreso");
        insertReturn(item, "BUENO", 1, null);
        insertReturn(item, "DANADO", 1, "Pantalla rota");
        insertReturn(item, "CON_DESPERFECTOS", 1, "Rayón en la carcasa");

        assertThat(jdbc.queryForList("SELECT item_condition FROM loan_item_returns WHERE loan_item_id = ? "
                + "ORDER BY item_condition", String.class, item)).containsExactlyElementsOf(CONDITIONS);
    }

    @Test
    void unknownConditionsAreRejected() {
        long item = newItem(2);
        for (String unknown : List.of("ROTO", "INCOMPLETO", "")) {
            assertThatThrownBy(() -> insertReturn(item, unknown, 1, "Observacion")).as(unknown)
                    .isInstanceOf(DataAccessException.class).hasMessageContaining("item_condition");
        }
        assertThatThrownBy(() -> insertReturn(item, null, 1, "Observacion"))
                .isInstanceOf(DataAccessException.class).hasMessageContaining("item_condition");
    }

    @Test
    void theEnumComparesWithTheTableCollation() {
        // utf8mb4_0900_ai_ci: el ENUM no distingue mayusculas ni tildes, asi que "dañado" se guarda como DANADO. La
        // API nunca llega aqui con esos textos (Jackson exige el nombre exacto del enum de Java).
        long item = newItem(2);
        long id = insertReturn(item, "dañado", 1, "Pantalla rota");
        assertThat(jdbc.queryForObject("SELECT item_condition FROM loan_item_returns WHERE id = ?", String.class, id))
                .isEqualTo("DANADO");
    }

    // ---------------------------------------------------------------- CHECK, unico y llave foranea

    @Test
    void quantityIsAtLeastOne() {
        insertReturn(newItem(1), "BUENO", 1, null);
        for (int quantity : List.of(0, -1)) {
            assertThatThrownBy(() -> insertReturn(newItem(1), "BUENO", quantity, null)).as(String.valueOf(quantity))
                    .isInstanceOf(DataAccessException.class).hasMessageContaining("chk_loan_item_returns_quantity");
        }
    }

    @Test
    void notesAreRequiredAndNotBlankOutsideBueno() {
        for (String condition : List.of("CON_DESPERFECTOS", "DANADO", "PERDIDO")) {
            for (String blank : new String[] {null, "", "   "}) {
                assertThatThrownBy(() -> insertReturn(newItem(1), condition, 1, blank)).as(condition + " [" + blank + "]")
                        .isInstanceOf(DataAccessException.class).hasMessageContaining("chk_loan_item_returns_notes");
            }
            insertReturn(newItem(1), condition, 1, "Observacion");
        }
    }

    @Test
    void notesAreOptionalButNotBlankInBueno() {
        insertReturn(newItem(1), "BUENO", 1, null);
        insertReturn(newItem(1), "BUENO", 1, "Sin novedad");
        for (String blank : List.of("", "   ")) {
            assertThatThrownBy(() -> insertReturn(newItem(1), "BUENO", 1, blank)).as("[" + blank + "]")
                    .isInstanceOf(DataAccessException.class).hasMessageContaining("chk_loan_item_returns_notes");
        }
    }

    @Test
    void notesAcceptUpTo500Characters() {
        insertReturn(newItem(1), "CON_DESPERFECTOS", 1, "ñ".repeat(500));
        assertThatThrownBy(() -> insertReturn(newItem(1), "CON_DESPERFECTOS", 1, "x".repeat(501)))
                .isInstanceOf(DataAccessException.class).hasMessageContaining("notes");
    }

    @Test
    void oneRowPerItemAndConditionAndAnExistingItem() {
        long item = newItem(3);
        insertReturn(item, "BUENO", 2, null);

        assertThatThrownBy(() -> insertReturn(item, "BUENO", 1, null)).isInstanceOf(DuplicateKeyException.class)
                .hasMessageContaining("uk_loan_item_returns_item_condition");
        // El mismo estado en otro item y otro estado en el mismo item si se admiten.
        insertReturn(item, "CON_DESPERFECTOS", 1, "Rayón en la carcasa");
        insertReturn(newItem(1), "BUENO", 1, null);
        assertThatThrownBy(() -> insertReturn(Long.MAX_VALUE, "BUENO", 1, null))
                .isInstanceOf(DataAccessException.class).hasMessageContaining("fk_loan_item_returns_loan_item");
    }

    // ---------------------------------------------------------------- mapeo JPA y repositorio

    @Test
    void entityRowsArePersistedAndReadInBlockWithoutInitializingTheItem() {
        long first = newItem(2);
        long second = newItem(1);
        long other = newItem(1);
        tx.executeWithoutResult(s -> {
            LoanItem a = em.getReference(LoanItem.class, first);
            LoanItem b = em.getReference(LoanItem.class, second);
            // Orden de insercion distinto del orden de lectura.
            returns.saveAll(List.of(
                    LoanItemReturn.of(a, ReturnCondition.CON_DESPERFECTOS, 1, "  Rayón en la carcasa  "),
                    LoanItemReturn.of(a, ReturnCondition.BUENO, 1, "   "),
                    LoanItemReturn.of(b, ReturnCondition.BUENO, 1, null)));
            returns.save(LoanItemReturn.of(em.getReference(LoanItem.class, other), ReturnCondition.BUENO, 1, null));
        });

        List<LoanItemReturn> page =
                returns.findByLoanItemIdInAndDeletedAtIsNullOrderByLoanItemIdAscConditionAscIdAsc(List.of(first, second));
        assertThat(page).extracting(r -> r.getLoanItemId() + ":" + r.getCondition() + ":" + r.getQuantity() + ":"
                        + r.getNotes())
                .containsExactly(first + ":BUENO:1:null", first + ":CON_DESPERFECTOS:1:Rayón en la carcasa",
                        second + ":BUENO:1:null");
        assertThat(page).allSatisfy(r -> {
            assertThat(Hibernate.isInitialized(r.getLoanItem())).isFalse();
            assertThat(r.getCreatedAt()).isNotNull();
            assertThat(r.getDeletedAt()).isNull();
        });
        assertThat(jdbc.queryForMap("SELECT item_condition, notes FROM loan_item_returns WHERE loan_item_id = ? "
                + "AND item_condition = 'CON_DESPERFECTOS'", first))
                .containsEntry("item_condition", "CON_DESPERFECTOS").containsEntry("notes", "Rayón en la carcasa");
    }

    @Test
    void removingAnEntityIsASoftDeleteThatTheRepositoryFilters() {
        long item = newItem(1);
        Long id = tx.execute(s -> returns.save(LoanItemReturn.of(em.getReference(LoanItem.class, item),
                ReturnCondition.BUENO, 1, null)).getId());

        // Red de seguridad de @SQLDelete: eliminar la entidad es un borrado logico.
        tx.executeWithoutResult(s -> em.remove(em.find(LoanItemReturn.class, id)));

        assertThat(jdbc.queryForObject("SELECT deleted_at FROM loan_item_returns WHERE id = ?", LocalDateTime.class, id))
                .isNotNull();
        assertThat(returns.findByLoanItemIdInAndDeletedAtIsNullOrderByLoanItemIdAscConditionAscIdAsc(List.of(item)))
                .isEmpty();
        // Sin @SQLRestriction: sigue visible por id. El unico incluye las filas borradas (S-9: ningun flujo las borra).
        assertThat(returns.findById(id)).isPresent();
        assertThatThrownBy(() -> insertReturn(item, "BUENO", 1, null)).isInstanceOf(DuplicateKeyException.class);
    }

    // ---------------------------------------------------------------- plan de ejecucion

    @Test
    void blockReadsUseTheUniqueIndexWithoutSorting() {
        DriverManagerDataSource isolated = isolatedDatabase("it_returns_plans");
        Flyway.configure().dataSource(isolated).locations("classpath:db/migration").load().migrate();
        JdbcTemplate plans = new JdbcTemplate(isolated);
        seedVolume(plans);
        plans.execute("ANALYZE TABLE loans, loan_items, loan_item_returns");
        long firstItem = plans.queryForObject("SELECT MIN(id) FROM loan_items", Long.class);
        String itemIds = java.util.stream.LongStream.range(firstItem, firstItem + 20).mapToObj(String::valueOf)
                .collect(Collectors.joining(", "));

        // Detalle o pagina de prestamos: devoluciones de sus items en una consulta, en el orden del repositorio.
        Map<String, Object> block = plans.queryForList("EXPLAIN SELECT r.id, r.loan_item_id, r.item_condition, "
                + "r.quantity, r.notes FROM loan_item_returns r WHERE r.loan_item_id IN (" + itemIds + ") "
                + "AND r.deleted_at IS NULL ORDER BY r.loan_item_id, r.item_condition, r.id").get(0);
        assertThat(block).containsEntry("key", "uk_loan_item_returns_item_condition");
        assertThat(String.valueOf(block.get("type"))).isIn("ref", "range");
        assertThat(String.valueOf(block.get("Extra"))).doesNotContain("filesort");

        // Devoluciones de un prestamo uniendo sus items: ambos pasos por indice.
        long aLoan = plans.queryForObject("SELECT MIN(loan_id) FROM loan_items", Long.class);
        List<Map<String, Object>> join = plans.queryForList("EXPLAIN SELECT r.id FROM loan_items li "
                + "JOIN loan_item_returns r ON r.loan_item_id = li.id AND r.deleted_at IS NULL "
                + "WHERE li.loan_id = " + aLoan + " AND li.deleted_at IS NULL");
        assertThat(step(join, "li")).containsEntry("key", "uk_loan_items_loan_equipment");
        assertThat(step(join, "r")).containsEntry("key", "uk_loan_item_returns_item_condition")
                .containsEntry("type", "ref");
    }

    // ---------------------------------------------------------------- utilidades

    /** Item de un prestamo DEVUELTO (filas validas para los CHECK de V4) con su propio equipo. */
    private long newItem(int quantity) {
        Map<String, Object> loan = new LinkedHashMap<>();
        loan.put("student_id", student);
        loan.put("status", "DEVUELTO");
        loan.put("start_date", D);
        loan.put("end_date", D.plusDays(2));
        loan.put("approved_at", at(D.minusDays(1), 10, 0));
        loan.put("approved_by", staff);
        loan.put("pickup_deadline", at(D, 10, 0));
        loan.put("delivered_at", at(D, 9, 0));
        loan.put("delivered_by", staff);
        loan.put("returned_at", at(D.plusDays(2), 12, 0));
        loan.put("returned_by", staff);
        long loanId = insert("loans", loan);
        return insert("loan_items", Map.of("loan_id", loanId, "equipment_id", equipment(5), "quantity", quantity));
    }

    private long insertReturn(long loanItemId, String condition, int quantity, String notes) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("loan_item_id", loanItemId);
        row.put("item_condition", condition);
        row.put("quantity", quantity);
        row.put("notes", notes);
        return insert("loan_item_returns", row);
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

    private static LocalDateTime at(LocalDate day, int hour, int minute) {
        return day.atTime(LocalTime.of(hour, minute));
    }

    private long user(String role) {
        String email = "it." + UUID.randomUUID().toString().replace("-", "") + "@institucion.edu";
        return insert("users", Map.of("full_name", "Cuenta " + role, "email", email, "password_hash", "x",
                "role", role));
    }

    private long equipment(int units) {
        Long categoryId = jdbc.queryForObject("SELECT MIN(id) FROM categories", Long.class);
        String code = "IT-R-" + UUID.randomUUID().toString().replace("-", "").substring(0, 16);
        return insert("equipment", Map.of("inventory_code", code, "name", "Equipo " + code, "category_id", categoryId,
                "total_units", units));
    }

    private static void assertColumn(Map<String, Map<String, Object>> columns, String name, String type,
            String nullable) {
        assertThat(columns).containsKey(name);
        assertThat(columns.get(name).get("COLUMN_TYPE")).as(name + " type").isEqualTo(type);
        assertThat(columns.get(name).get("IS_NULLABLE")).as(name + " nullable").isEqualTo(nullable);
    }

    private static Map<String, Object> step(List<Map<String, Object>> plan, String alias) {
        return plan.stream().filter(r -> alias.equals(r.get("table"))).findFirst().orElseThrow();
    }

    /**
     * Volumen para que el optimizador elija como en produccion: 61 usuarios, 200 equipos y 3 000 prestamos DEVUELTO
     * con 1 o 2 items y 1 o 2 lineas de devolucion por item (BUENO y, en la mitad de los items de 2 unidades,
     * CON_DESPERFECTOS con observacion). Todas las filas cumplen los CHECK de V4 y V5.
     */
    private static void seedVolume(JdbcTemplate plans) {
        plans.update("""
                INSERT INTO users (full_name, email, password_hash, role)
                WITH RECURSIVE seq (n) AS (SELECT 1 UNION ALL SELECT n + 1 FROM seq WHERE n < 61)
                SELECT CONCAT('Cuenta ', n), CONCAT('ret', n, '@institucion.edu'), 'x',
                       IF(n = 61, 'ENCARGADO', 'ESTUDIANTE')
                FROM seq
                """);
        plans.update("""
                INSERT INTO equipment (inventory_code, name, category_id, total_units)
                WITH RECURSIVE seq (n) AS (SELECT 1 UNION ALL SELECT n + 1 FROM seq WHERE n < 200)
                SELECT CONCAT('RET-', n), CONCAT('Equipo ', LPAD(n, 3, '0')), (SELECT MIN(id) FROM categories), 5
                FROM seq
                """);
        // 3 000 filas como 50 x 60 (cada CTE recursiva queda bajo cte_max_recursion_depth = 1000).
        plans.update("""
                INSERT INTO loans (student_id, status, start_date, end_date, approved_at, approved_by, pickup_deadline,
                                   delivered_at, delivered_by, returned_at, returned_by)
                WITH RECURSIVE a (i) AS (SELECT 0 UNION ALL SELECT i + 1 FROM a WHERE i < 49),
                     b (j) AS (SELECT 0 UNION ALL SELECT j + 1 FROM b WHERE j < 59),
                     seq AS (SELECT i * 60 + j + 1 AS n FROM a CROSS JOIN b),
                     base AS (
                       SELECT n, DATE '2031-01-01' + INTERVAL (n % 360) DAY AS d, n % 7 AS len,
                              (SELECT MIN(id) FROM users WHERE role = 'ESTUDIANTE') + n % 60 AS student,
                              (SELECT MIN(id) FROM users WHERE role = 'ENCARGADO') AS staff
                       FROM seq)
                SELECT student, 'DEVUELTO', d, d + INTERVAL len DAY, TIMESTAMP(d - INTERVAL 1 DAY, '10:00:00'), staff,
                       TIMESTAMP(d, '10:00:00'), TIMESTAMP(d, '09:00:00'), staff,
                       TIMESTAMP(d + INTERVAL len DAY, '12:00:00'), staff
                FROM base
                """);
        plans.update("""
                INSERT INTO loan_items (loan_id, equipment_id, quantity)
                SELECT l.id, e0.id + (l.id * 7) % 200, 1 + l.id % 2
                FROM loans l CROSS JOIN (SELECT MIN(id) AS id FROM equipment) e0
                UNION ALL
                SELECT l.id, e0.id + (l.id * 7 + 3) % 200, 1
                FROM loans l CROSS JOIN (SELECT MIN(id) AS id FROM equipment) e0
                WHERE l.id % 3 = 0
                """);
        plans.update("""
                INSERT INTO loan_item_returns (loan_item_id, item_condition, quantity, notes)
                SELECT id, 'BUENO', IF(quantity = 2 AND id % 2 = 0, 1, quantity), NULL FROM loan_items
                UNION ALL
                SELECT id, 'CON_DESPERFECTOS', 1, 'Rayon en la carcasa' FROM loan_items
                WHERE quantity = 2 AND id % 2 = 0
                """);
        assertThat(plans.queryForObject("SELECT COUNT(*) FROM loans", Integer.class)).isEqualTo(3000);
        // La suma por item iguala lo prestado (RN-05c.2), aunque esa regla la exige el servicio y no un CHECK.
        assertThat(plans.queryForObject("SELECT COUNT(*) FROM loan_items li WHERE li.quantity <> "
                + "(SELECT SUM(r.quantity) FROM loan_item_returns r WHERE r.loan_item_id = li.id)", Integer.class))
                .isZero();
    }
}
