package co.prestalab.loans;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import co.prestalab.loans.domain.ClosureReason;
import co.prestalab.loans.domain.LoanStatus;
import co.prestalab.loans.entity.Loan;
import co.prestalab.loans.entity.LoanItem;
import co.prestalab.loans.entity.LoanStatusHistory;
import co.prestalab.loans.repository.LoanItemRepository;
import co.prestalab.loans.repository.LoanRepository;
import co.prestalab.loans.repository.LoanStatusHistoryRepository;
import co.prestalab.support.AbstractMySqlIT;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.hibernate.Hibernate;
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
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * PLAB-56: migracion V4__loans.sql contra MySQL 8 real (Flyway + ddl-auto=validate). Cubre el esquema (tablas,
 * columnas, columna generada, indices, llaves foraneas y CHECK), que todos los estados y motivos de cierre del dominio
 * son representables, que los CHECK rechazan cada regla de una sola fila, el mapeo JPA de {@link Loan},
 * {@link LoanItem} y {@link LoanStatusHistory} y los planes de las consultas de retencion y de las bandejas.
 * PLAB-59 la amplia con los casos de uso.
 *
 * <p>Base compartida y sin borrar datos: cada prueba crea sus propios usuarios y equipos. Las fechas estan en 2031 y
 * son fijas, porque ningun CHECK depende de "hoy".
 */
@SpringBootTest
@ActiveProfiles("dev")
class LoansMigrationIT extends AbstractMySqlIT {

    private static final List<String> STATUSES =
            List.of("SOLICITADO", "APROBADO", "RECHAZADO", "CANCELADO", "ENTREGADO", "VENCIDO", "DEVUELTO");

    /** Dia de inicio de los prestamos de prueba. */
    private static final LocalDate D = LocalDate.of(2031, 3, 10);

    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private TransactionTemplate tx;
    @Autowired
    private LoanRepository loans;
    @Autowired
    private LoanItemRepository items;
    @Autowired
    private LoanStatusHistoryRepository history;
    @PersistenceContext
    private EntityManager em;

    private long student;
    private long staff;
    private long equipmentId;

    @BeforeEach
    void createActors() {
        student = user("ESTUDIANTE");
        staff = user("ENCARGADO");
        equipmentId = equipment(5);
    }

    // ---------------------------------------------------------------- esquema

    @Test
    void flywayAppliedV4() {
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM flyway_schema_history WHERE version = '4' "
                + "AND script = 'V4__loans.sql' AND success = 1", Integer.class)).isEqualTo(1);
    }

    @Test
    void tablesAreInnoDbWithUtf8mb4AccentAndCaseInsensitiveCollation() {
        assertThat(jdbc.queryForList("SELECT CONCAT(TABLE_NAME, ':', ENGINE, ':', TABLE_COLLATION) "
                        + "FROM information_schema.TABLES WHERE TABLE_SCHEMA = DATABASE() "
                        + "AND TABLE_NAME IN ('loans', 'loan_items', 'loan_status_history') ORDER BY TABLE_NAME",
                String.class))
                .containsExactly("loan_items:InnoDB:utf8mb4_0900_ai_ci", "loan_status_history:InnoDB:utf8mb4_0900_ai_ci",
                        "loans:InnoDB:utf8mb4_0900_ai_ci");
    }

    @Test
    void loansColumnsMatchTheDataModel() {
        Map<String, Map<String, Object>> columns = columns("loans");

        assertThat(columns).hasSize(21);
        assertColumn(columns, "id", "bigint", "NO");
        assertThat(columns.get("id").get("EXTRA")).isEqualTo("auto_increment");
        assertColumn(columns, "student_id", "bigint", "NO");
        assertColumn(columns, "status", "enum('SOLICITADO','APROBADO','RECHAZADO','CANCELADO','ENTREGADO','VENCIDO',"
                + "'DEVUELTO')", "NO");
        assertThat(columns.get("status").get("COLUMN_DEFAULT")).isEqualTo("SOLICITADO");
        assertColumn(columns, "start_date", "date", "NO");
        assertColumn(columns, "end_date", "date", "NO");
        for (String instant : List.of("approved_at", "pickup_deadline", "delivered_at", "returned_at", "closed_at")) {
            assertColumn(columns, instant, "datetime", "YES");
        }
        for (String actor : List.of("approved_by", "delivered_by", "returned_by", "closed_by")) {
            assertColumn(columns, actor, "bigint", "YES");
        }
        assertColumn(columns, "effective_end_date", "date", "YES");
        assertThat(columns.get("effective_end_date").get("EXTRA")).isEqualTo("STORED GENERATED");
        assertThat(((String) columns.get("effective_end_date").get("GENERATION_EXPRESSION")).replace("`", ""))
                .isEqualTo("greatest(end_date,cast(delivered_at as date))");
        assertColumn(columns, "closure_reason", "enum('RECHAZO_MANUAL','NO_RECOGIDO','SIN_RESOLVER_A_TIEMPO',"
                + "'EQUIPO_DADO_DE_BAJA','CANCELACION_USUARIO')", "YES");
        assertColumn(columns, "closure_note", "varchar(250)", "YES");
        assertColumn(columns, "version", "bigint", "NO");
        assertThat(columns.get("version").get("COLUMN_DEFAULT")).isEqualTo("0");
        assertAuditColumns(columns);
    }

    @Test
    void loanItemsAndHistoryColumnsMatchTheDataModel() {
        Map<String, Map<String, Object>> loanItems = columns("loan_items");
        assertThat(loanItems).hasSize(7);
        assertColumn(loanItems, "id", "bigint", "NO");
        assertColumn(loanItems, "loan_id", "bigint", "NO");
        assertColumn(loanItems, "equipment_id", "bigint", "NO");
        assertColumn(loanItems, "quantity", "int", "NO");
        assertAuditColumns(loanItems);

        Map<String, Map<String, Object>> statusHistory = columns("loan_status_history");
        String statusEnum = "enum('SOLICITADO','APROBADO','RECHAZADO','CANCELADO','ENTREGADO','VENCIDO','DEVUELTO')";
        assertThat(statusHistory).hasSize(9);
        assertColumn(statusHistory, "id", "bigint", "NO");
        assertColumn(statusHistory, "loan_id", "bigint", "NO");
        assertColumn(statusHistory, "from_status", statusEnum, "YES");
        assertColumn(statusHistory, "to_status", statusEnum, "NO");
        assertColumn(statusHistory, "changed_by", "bigint", "YES");
        assertColumn(statusHistory, "changed_at", "datetime", "NO");
        assertAuditColumns(statusHistory);
    }

    @Test
    void indexesMatchTheDataModel() {
        List<String> index = jdbc.queryForList("SELECT CONCAT(TABLE_NAME, '.', INDEX_NAME, ':', NON_UNIQUE, ':', "
                + "SEQ_IN_INDEX, ':', COLUMN_NAME) FROM information_schema.STATISTICS WHERE TABLE_SCHEMA = DATABASE() "
                + "AND TABLE_NAME IN ('loans', 'loan_items', 'loan_status_history') "
                + "ORDER BY TABLE_NAME, INDEX_NAME, SEQ_IN_INDEX", String.class);

        assertThat(index).containsExactlyInAnyOrder(
                "loans.PRIMARY:0:1:id",
                "loans.idx_loans_student_status_start:1:1:student_id",
                "loans.idx_loans_student_status_start:1:2:status",
                "loans.idx_loans_student_status_start:1:3:start_date",
                "loans.idx_loans_status_start:1:1:status",
                "loans.idx_loans_status_start:1:2:start_date",
                "loans.idx_loans_status_pickup:1:1:status",
                "loans.idx_loans_status_pickup:1:2:pickup_deadline",
                "loans.idx_loans_status_effective_end:1:1:status",
                "loans.idx_loans_status_effective_end:1:2:effective_end_date",
                "loans.idx_loans_approved_by:1:1:approved_by",
                "loans.idx_loans_delivered_by:1:1:delivered_by",
                "loans.idx_loans_returned_by:1:1:returned_by",
                "loans.idx_loans_closed_by:1:1:closed_by",
                "loan_items.PRIMARY:0:1:id",
                "loan_items.uk_loan_items_loan_equipment:0:1:loan_id",
                "loan_items.uk_loan_items_loan_equipment:0:2:equipment_id",
                "loan_items.idx_loan_items_equipment_loan:1:1:equipment_id",
                "loan_items.idx_loan_items_equipment_loan:1:2:loan_id",
                "loan_items.idx_loan_items_equipment_loan:1:3:quantity",
                "loan_status_history.PRIMARY:0:1:id",
                "loan_status_history.idx_loan_status_history_loan_changed:1:1:loan_id",
                "loan_status_history.idx_loan_status_history_loan_changed:1:2:changed_at",
                "loan_status_history.idx_loan_status_history_changed_by:1:1:changed_by");
    }

    @Test
    void foreignKeysAreRestrictAndPointToTheirTables() {
        List<String> fks = jdbc.queryForList("SELECT CONCAT(rc.CONSTRAINT_NAME, ':', kcu.COLUMN_NAME, '->', "
                + "rc.REFERENCED_TABLE_NAME, '.', kcu.REFERENCED_COLUMN_NAME, ':', rc.UPDATE_RULE, ':', rc.DELETE_RULE) "
                + "FROM information_schema.REFERENTIAL_CONSTRAINTS rc "
                + "JOIN information_schema.KEY_COLUMN_USAGE kcu ON kcu.CONSTRAINT_SCHEMA = rc.CONSTRAINT_SCHEMA "
                + "AND kcu.CONSTRAINT_NAME = rc.CONSTRAINT_NAME "
                + "WHERE rc.CONSTRAINT_SCHEMA = DATABASE() "
                + "AND rc.TABLE_NAME IN ('loans', 'loan_items', 'loan_status_history')", String.class);

        assertThat(fks).containsExactlyInAnyOrder(
                "fk_loans_student:student_id->users.id:RESTRICT:RESTRICT",
                "fk_loans_approved_by:approved_by->users.id:RESTRICT:RESTRICT",
                "fk_loans_delivered_by:delivered_by->users.id:RESTRICT:RESTRICT",
                "fk_loans_returned_by:returned_by->users.id:RESTRICT:RESTRICT",
                "fk_loans_closed_by:closed_by->users.id:RESTRICT:RESTRICT",
                "fk_loan_items_loan:loan_id->loans.id:RESTRICT:RESTRICT",
                "fk_loan_items_equipment:equipment_id->equipment.id:RESTRICT:RESTRICT",
                "fk_loan_status_history_loan:loan_id->loans.id:RESTRICT:RESTRICT",
                "fk_loan_status_history_changed_by:changed_by->users.id:RESTRICT:RESTRICT");
    }

    @Test
    void checkConstraintsExist() {
        // Por tabla y no por prefijo: chk_loan% tambien abarca los CHECK de loan_item_returns (V5, PLAB-78).
        assertThat(jdbc.queryForList("SELECT CONSTRAINT_NAME FROM information_schema.TABLE_CONSTRAINTS "
                        + "WHERE CONSTRAINT_SCHEMA = DATABASE() AND CONSTRAINT_TYPE = 'CHECK' "
                        + "AND TABLE_NAME IN ('loans', 'loan_items', 'loan_status_history') "
                        + "ORDER BY CONSTRAINT_NAME", String.class))
                .containsExactly("chk_loan_items_quantity", "chk_loan_status_history_transition",
                        "chk_loans_approval_fields", "chk_loans_approval_status", "chk_loans_closure",
                        "chk_loans_closure_reason", "chk_loans_closure_timing", "chk_loans_date_range",
                        "chk_loans_delivery", "chk_loans_return", "chk_loans_timeline", "chk_loans_version");
    }

    // ---------------------------------------------------------------- todos los estados y motivos son representables

    @Test
    void everyStatusAndClosureReasonIsRepresentable() {
        Map<String, Long> ids = new LinkedHashMap<>();
        ids.put("SOLICITADO", insertLoan(requested()));
        ids.put("APROBADO", insertLoan(approved()));
        ids.put("ENTREGADO", insertLoan(delivered()));
        ids.put("VENCIDO", insertLoan(with(delivered(), "status", "VENCIDO")));
        ids.put("DEVUELTO", insertLoan(returned()));
        ids.put("RECHAZO_MANUAL", insertLoan(rejectedManually("Equipo reservado para examen")));
        ids.put("EQUIPO_DADO_DE_BAJA", insertLoan(rejectedForRetiredEquipment()));
        ids.put("SIN_RESOLVER_A_TIEMPO", insertLoan(unresolved()));
        ids.put("NO_RECOGIDO", insertLoan(notPickedUp()));
        ids.put("CANCELADO_SOLICITADO", insertLoan(cancelledRequested(null)));
        ids.put("CANCELADO_APROBADO", insertLoan(cancelledApproved("Ya no lo necesito")));

        Map<String, String> statusById = new HashMap<>();
        jdbc.queryForList("SELECT id, status, closure_reason FROM loans WHERE id IN (" + joined(ids.values()) + ")")
                .forEach(r -> statusById.put(String.valueOf(r.get("id")),
                        r.get("status") + (r.get("closure_reason") == null ? "" : "/" + r.get("closure_reason"))));
        assertThat(statusById).hasSize(ids.size());
        assertThat(statusById.values()).containsExactlyInAnyOrder("SOLICITADO", "APROBADO", "ENTREGADO", "VENCIDO",
                "DEVUELTO", "RECHAZADO/RECHAZO_MANUAL", "RECHAZADO/EQUIPO_DADO_DE_BAJA",
                "RECHAZADO/SIN_RESOLVER_A_TIEMPO", "RECHAZADO/NO_RECOGIDO", "CANCELADO/CANCELACION_USUARIO",
                "CANCELADO/CANCELACION_USUARIO");
        assertThat(statusById.values().stream().map(s -> s.split("/")[0]).collect(Collectors.toSet()))
                .containsExactlyInAnyOrderElementsOf(STATUSES);
        // Una solicitud nace SOLICITADO y con version 0 si no se indica (DEFAULT).
        assertThat(jdbc.queryForMap("SELECT status, version FROM loans WHERE id = ?", ids.get("SOLICITADO")))
                .containsEntry("status", "SOLICITADO").containsEntry("version", 0L);
    }

    @Test
    void boundaryValuesOfEachRuleAreAccepted() {
        // Rango de 7 dias y de 1 dia (RN-04.2).
        insertLoan(with(requested(), "end_date", D.plusDays(6)));
        insertLoan(with(requested(), "end_date", D));
        // Aprobacion el mismo dia de inicio con plazo que cruza al dia siguiente y sobrepasa la fecha fin (RN-05a.12).
        insertLoan(with(approved(), "end_date", D, "approved_at", at(D, 17, 0), "pickup_deadline", at(D.plusDays(1), 10, 0)));
        // Entrega un segundo antes del plazo (RN-05b.3).
        insertLoan(with(delivered(), "delivered_at", at(D, 9, 59, 59)));
        // Motivo del rechazo manual de 10 y de 250 caracteres (RN-05a.2), recortado por el servicio.
        insertLoan(rejectedManually("0123456789"));
        insertLoan(rejectedManually("x".repeat(250)));
        // Cierres en el borde de su ventana (A-12).
        insertLoan(with(notPickedUp(), "closed_at", at(D, 10, 0)));
        insertLoan(with(unresolved(), "closed_at", at(D.plusDays(1), 0, 0)));
        insertLoan(with(cancelledRequested("Cambio de planes"), "closed_at", at(D, 23, 59, 59)));
        insertLoan(with(cancelledApproved(null), "closed_at", at(D, 9, 59, 59)));
        insertLoan(with(rejectedManually("Equipo reservado"), "closed_at", at(D, 16, 0)));
        // Devolucion en el mismo instante de la entrega.
        insertLoan(with(returned(), "returned_at", at(D, 9, 0)));
    }

    @Test
    void effectiveEndDateIsGeneratedFromTheEndDateAndTheDeliveryDay() {
        long beforeDelivery = insertLoan(approved());
        long onTime = insertLoan(delivered());
        // PA-25: prestamo de 1 dia aprobado a las 4:00 PM y entregado a las 9:00 AM del dia siguiente.
        long late = insertLoan(with(delivered(), "end_date", D, "approved_at", at(D, 16, 0),
                "pickup_deadline", at(D.plusDays(1), 10, 0), "delivered_at", at(D.plusDays(1), 9, 0)));

        assertThat(effectiveEndDate(beforeDelivery)).isNull();
        assertThat(effectiveEndDate(onTime)).isEqualTo(D.plusDays(2));
        assertThat(effectiveEndDate(late)).isEqualTo(D.plusDays(1));
        assertThatThrownBy(() -> insertLoan(with(requested(), "effective_end_date", D)))
                .isInstanceOf(DataAccessException.class).hasMessageContaining("effective_end_date");
    }

    // ---------------------------------------------------------------- CHECK de loans

    @Test
    void dateRangeAllowsOneToSevenDays() {
        assertViolates("chk_loans_date_range", with(requested(), "end_date", D.minusDays(1)));
        assertViolates("chk_loans_date_range", with(requested(), "end_date", D.plusDays(7)));
    }

    @Test
    void approvalIsAllOrNothingAndMatchesTheStatus() {
        assertViolates("chk_loans_approval_fields", with(approved(), "approved_by", null));
        assertViolates("chk_loans_approval_status", with(approved(), "status", "SOLICITADO"));
        assertViolates("chk_loans_approval_status",
                with(requested(), "status", "APROBADO"));
    }

    @Test
    void deliveryAndReturnMilestonesMatchTheStatus() {
        assertViolates("chk_loans_delivery", with(delivered(), "status", "APROBADO"));
        assertViolates("chk_loans_delivery", with(delivered(), "delivered_by", null));
        assertViolates("chk_loans_delivery", with(approved(), "status", "VENCIDO"));
        assertViolates("chk_loans_return", with(returned(), "status", "ENTREGADO"));
        assertViolates("chk_loans_return", with(delivered(), "status", "DEVUELTO"));
        assertViolates("chk_loans_return", with(returned(), "returned_by", null));
    }

    @Test
    void closureFieldsExistOnlyForRejectedOrCancelledLoans() {
        assertViolates("chk_loans_closure", with(rejectedManually("Equipo reservado"), "closure_reason", null));
        assertViolates("chk_loans_closure", with(requested(), "closure_note", "Nota suelta"));
        assertViolates("chk_loans_closure", with(approved(), "closed_at", at(D, 9, 0)));
        assertViolates("chk_loans_closure", with(delivered(), "closed_by", staff));
    }

    @Test
    void eachClosureReasonHasItsShape() {
        assertViolates("chk_loans_closure_reason", with(cancelledRequested(null), "status", "RECHAZADO"));
        assertViolates("chk_loans_closure_reason", with(cancelledRequested(null), "closed_by", null));
        assertViolates("chk_loans_closure_reason", cancelledRequested("   "));
        assertViolates("chk_loans_closure_reason", with(rejectedManually("Equipo reservado"), "status", "CANCELADO"));
        assertViolates("chk_loans_closure_reason", rejectedManually("No"));
        assertViolates("chk_loans_closure_reason", rejectedManually("   abc      "));
        assertViolates("chk_loans_closure_reason", with(rejectedManually("Equipo reservado"), "closed_by", null));
        // Un APROBADO no se rechaza a mano (RN-05a.1).
        assertViolates("chk_loans_closure_reason", with(rejectedManually("Equipo reservado"),
                "approved_at", at(D.minusDays(1), 10, 0), "approved_by", staff, "pickup_deadline", at(D, 10, 0)));
        assertViolates("chk_loans_closure_reason", with(rejectedForRetiredEquipment(), "closure_note", "Con nota"));
        assertViolates("chk_loans_closure_reason", with(rejectedForRetiredEquipment(), "closed_by", null));
        assertViolates("chk_loans_closure_reason", with(unresolved(), "closed_by", staff));
        assertViolates("chk_loans_closure_reason", with(unresolved(),
                "approved_at", at(D.minusDays(1), 10, 0), "approved_by", staff, "pickup_deadline", at(D, 10, 0)));
        assertViolates("chk_loans_closure_reason", with(notPickedUp(), "closed_by", staff));
        assertViolates("chk_loans_closure_reason", with(notPickedUp(), "closure_note", "Con nota"));
    }

    @Test
    void milestonesFollowTheTimeline() {
        // Aprobacion despues del dia de inicio (RN-05a.8).
        assertViolates("chk_loans_timeline", with(approved(),
                "approved_at", at(D.plusDays(1), 8, 0), "pickup_deadline", at(D.plusDays(1), 10, 0)));
        // Plazo anterior a la aprobacion o al dia de inicio.
        assertViolates("chk_loans_timeline", with(approved(), "pickup_deadline", at(D.minusDays(1), 9, 0)));
        assertViolates("chk_loans_timeline", with(approved(),
                "approved_at", at(D.minusDays(2), 10, 0), "pickup_deadline", at(D.minusDays(1), 10, 0)));
        // Entrega en el plazo exacto, antes del dia de inicio o antes de la aprobacion (RN-05b.3).
        assertViolates("chk_loans_timeline", with(delivered(), "delivered_at", at(D, 10, 0)));
        assertViolates("chk_loans_timeline", with(delivered(), "delivered_at", at(D.minusDays(1), 16, 0)));
        assertViolates("chk_loans_timeline", with(delivered(),
                "approved_at", at(D, 9, 0), "pickup_deadline", at(D, 11, 0), "delivered_at", at(D, 8, 30)));
        // Devolucion anterior a la entrega.
        assertViolates("chk_loans_timeline", with(returned(), "returned_at", at(D, 8, 59, 59)));
        // Cancelacion de un APROBADO anterior a su aprobacion.
        assertViolates("chk_loans_timeline", with(cancelledApproved(null), "closed_at", at(D.minusDays(1), 9, 0)));
    }

    @Test
    void eachClosureHappensWithinItsTimeWindow() {
        assertViolates("chk_loans_closure_timing", with(notPickedUp(), "closed_at", at(D, 9, 59, 59)));
        assertViolates("chk_loans_closure_timing", with(unresolved(), "closed_at", at(D, 23, 59, 59)));
        assertViolates("chk_loans_closure_timing", with(rejectedManually("Equipo reservado"),
                "closed_at", at(D.plusDays(1), 8, 0)));
        assertViolates("chk_loans_closure_timing", with(rejectedForRetiredEquipment(),
                "closed_at", at(D.plusDays(1), 8, 0)));
        assertViolates("chk_loans_closure_timing", with(cancelledRequested(null),
                "closed_at", at(D.plusDays(1), 0, 0)));
        assertViolates("chk_loans_closure_timing", with(cancelledApproved(null), "closed_at", at(D, 10, 0)));
    }

    @Test
    void enumsVersionAndForeignKeysAreEnforced() {
        assertViolates("chk_loans_version", with(requested(), "version", -1));
        assertViolates("status", with(requested(), "status", "PERDIDO"));
        assertViolates("closure_reason", with(cancelledRequested(null), "closure_reason", "CUENTA_DADA_DE_BAJA"));
        assertViolates("closure_note", with(cancelledRequested("x".repeat(251))));
        assertViolates("fk_loans_student", with(requested(), "student_id", Long.MAX_VALUE));
        assertViolates("fk_loans_approved_by", with(approved(), "approved_by", Long.MAX_VALUE));
        assertViolates("fk_loans_delivered_by", with(delivered(), "delivered_by", Long.MAX_VALUE));
        assertViolates("fk_loans_returned_by", with(returned(), "returned_by", Long.MAX_VALUE));
        assertViolates("fk_loans_closed_by", with(cancelledRequested(null), "closed_by", Long.MAX_VALUE));
    }

    // ---------------------------------------------------------------- loan_items

    @Test
    void loanItemsRequirePositiveQuantityOneRowPerEquipmentAndExistingParents() {
        long loanId = insertLoan(requested());
        insert("loan_items", Map.of("loan_id", loanId, "equipment_id", equipmentId, "quantity", 1));

        assertThatThrownBy(() -> insert("loan_items", Map.of("loan_id", loanId, "equipment_id", equipmentId,
                "quantity", 2))).isInstanceOf(DuplicateKeyException.class)
                .hasMessageContaining("uk_loan_items_loan_equipment");
        long other = equipment(1);
        assertThatThrownBy(() -> insert("loan_items", Map.of("loan_id", loanId, "equipment_id", other, "quantity", 0)))
                .isInstanceOf(DataAccessException.class).hasMessageContaining("chk_loan_items_quantity");
        assertThatThrownBy(() -> insert("loan_items", Map.of("loan_id", loanId, "equipment_id", Long.MAX_VALUE,
                "quantity", 1))).isInstanceOf(DataAccessException.class).hasMessageContaining("fk_loan_items_equipment");
        assertThatThrownBy(() -> insert("loan_items", Map.of("loan_id", Long.MAX_VALUE, "equipment_id", other,
                "quantity", 1))).isInstanceOf(DataAccessException.class).hasMessageContaining("fk_loan_items_loan");
        // Un equipo dado de baja sigue referenciado por sus prestamos (R-7): la FK no mira deleted_at.
        jdbc.update("UPDATE equipment SET deleted_at = CURRENT_TIMESTAMP WHERE id = ?", other);
        insert("loan_items", Map.of("loan_id", loanId, "equipment_id", other, "quantity", 3));
    }

    // ---------------------------------------------------------------- loan_status_history

    @Test
    void historyAcceptsExactlyTheTransitionsOfTheStateDiagram() {
        long loanId = insertLoan(requested());
        Set<String> valid = Set.of("null>SOLICITADO", "SOLICITADO>APROBADO", "SOLICITADO>RECHAZADO",
                "SOLICITADO>CANCELADO", "APROBADO>ENTREGADO", "APROBADO>RECHAZADO", "APROBADO>CANCELADO",
                "ENTREGADO>VENCIDO", "ENTREGADO>DEVUELTO", "VENCIDO>DEVUELTO");
        List<String> accepted = new ArrayList<>();
        List<String> rejected = new ArrayList<>();
        List<String> from = new ArrayList<>(STATUSES);
        from.add(0, null);

        for (String fromStatus : from) {
            for (String toStatus : STATUSES) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("loan_id", loanId);
                row.put("from_status", fromStatus);
                row.put("to_status", toStatus);
                row.put("changed_by", null);
                row.put("changed_at", at(D, 9, 0));
                String key = fromStatus + ">" + toStatus;
                try {
                    insert("loan_status_history", row);
                    accepted.add(key);
                } catch (DataAccessException e) {
                    assertThat(e).as(key).hasMessageContaining("chk_loan_status_history_transition");
                    rejected.add(key);
                }
            }
        }

        assertThat(accepted).containsExactlyInAnyOrderElementsOf(valid);
        assertThat(rejected).hasSize(8 * 7 - valid.size());
    }

    @Test
    void historyRequiresAnExistingLoanAndActor() {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("loan_id", Long.MAX_VALUE);
        row.put("to_status", "SOLICITADO");
        row.put("changed_at", at(D, 9, 0));
        assertThatThrownBy(() -> insert("loan_status_history", row))
                .isInstanceOf(DataAccessException.class).hasMessageContaining("fk_loan_status_history_loan");

        row.put("loan_id", insertLoan(requested()));
        row.put("changed_by", Long.MAX_VALUE);
        assertThatThrownBy(() -> insert("loan_status_history", row))
                .isInstanceOf(DataAccessException.class).hasMessageContaining("fk_loan_status_history_changed_by");
    }

    // ---------------------------------------------------------------- mapeo JPA y repositorios

    @Test
    void entityLifecycleFromRequestToReturnIsPersistedWithItsHistory() {
        long second = equipment(2);
        // Prestamo de 1 dia aprobado a las 4:00 PM con plazo al dia siguiente y entregado despues de la fecha fin.
        Long loanId = tx.execute(s -> {
            Loan loan = loans.saveAndFlush(Loan.request(student, D, D));
            items.saveAll(List.of(LoanItem.of(loan, equipmentId, 2), LoanItem.of(loan, second, 1)));
            history.save(LoanStatusHistory.record(loan, null, LoanStatus.SOLICITADO, student, at(D.minusDays(2), 8, 0)));
            return loan.getId();
        });
        transition(loanId, loan -> {
            loan.approve(staff, at(D, 16, 0), at(D.plusDays(1), 10, 0));
            return LoanStatusHistory.record(loan, LoanStatus.SOLICITADO, LoanStatus.APROBADO, staff, at(D, 16, 0));
        });
        // 09:00:00.7 se trunca a segundos (DATETIME sin fracciones).
        LocalDateTime deliveredAt = at(D.plusDays(1), 9, 0).plusNanos(700_000_000);
        Loan afterDelivery = transition(loanId, loan -> {
            loan.deliver(staff, deliveredAt);
            return LoanStatusHistory.record(loan, LoanStatus.APROBADO, LoanStatus.ENTREGADO, staff, deliveredAt);
        });
        // @Generated: la fecha fin efectiva se lee de MySQL tras la actualizacion (PA-25).
        assertThat(afterDelivery.getEffectiveEndDate()).isEqualTo(D.plusDays(1));
        assertThat(afterDelivery.getDeliveredAt()).isEqualTo(at(D.plusDays(1), 9, 0));
        transition(loanId, loan -> {
            loan.markOverdue();
            return LoanStatusHistory.record(loan, LoanStatus.ENTREGADO, LoanStatus.VENCIDO, null, at(D.plusDays(2), 0, 5));
        });
        Loan returnedLoan = transition(loanId, loan -> {
            loan.registerReturn(staff, at(D.plusDays(3), 11, 0));
            return LoanStatusHistory.record(loan, LoanStatus.VENCIDO, LoanStatus.DEVUELTO, staff, at(D.plusDays(3), 11, 0));
        });

        assertThat(returnedLoan.getVersion()).isEqualTo(4L);
        Map<String, Object> row = jdbc.queryForMap("SELECT status, student_id, approved_by, pickup_deadline, "
                + "delivered_by, delivered_at, returned_by, effective_end_date, closed_at, version, created_at, deleted_at "
                + "FROM loans WHERE id = ?", loanId);
        assertThat(row).containsEntry("status", "DEVUELTO").containsEntry("student_id", student)
                .containsEntry("approved_by", staff).containsEntry("delivered_by", staff)
                .containsEntry("returned_by", staff).containsEntry("version", 4L)
                .containsEntry("pickup_deadline", at(D.plusDays(1), 10, 0))
                .containsEntry("delivered_at", at(D.plusDays(1), 9, 0));
        assertThat(row.get("closed_at")).isNull();
        assertThat(row.get("deleted_at")).isNull();
        assertThat(row.get("created_at")).isNotNull();

        assertThat(history.findByLoanIdAndDeletedAtIsNullOrderByChangedAtAscIdAsc(loanId))
                .extracting(h -> h.getFromStatus() + ">" + h.getToStatus() + ":" + h.getChangedBy())
                .containsExactly("null>SOLICITADO:" + student, "SOLICITADO>APROBADO:" + staff,
                        "APROBADO>ENTREGADO:" + staff, "ENTREGADO>VENCIDO:null", "VENCIDO>DEVUELTO:" + staff);

        // Items de varios prestamos en una sola consulta, agrupables por loanId sin inicializar el proxy.
        Long otherLoan = tx.execute(s -> {
            Loan loan = loans.saveAndFlush(Loan.request(student, D, D.plusDays(1)));
            items.save(LoanItem.of(loan, equipmentId, 1));
            return loan.getId();
        });
        List<LoanItem> page = items.findByLoanIdInAndDeletedAtIsNullOrderByLoanIdAscIdAsc(List.of(loanId, otherLoan));
        assertThat(page).extracting(i -> i.getLoanId() + ":" + i.getEquipmentId() + ":" + i.getQuantity())
                .containsExactly(loanId + ":" + equipmentId + ":2", loanId + ":" + second + ":1",
                        otherLoan + ":" + equipmentId + ":1");
        assertThat(page).allSatisfy(i -> assertThat(Hibernate.isInitialized(i.getLoan())).isFalse());
    }

    @Test
    void everyClosureFromTheEntityPassesTheDatabaseChecks() {
        Map<ClosureReason, Long> closed = new LinkedHashMap<>();
        closed.put(ClosureReason.RECHAZO_MANUAL, saveClosed(false, l -> l.rejectManually(staff,
                "  Equipo reservado para examen  ", at(D, 12, 0))));
        closed.put(ClosureReason.EQUIPO_DADO_DE_BAJA, saveClosed(false,
                l -> l.rejectForRetiredEquipment(staff, at(D.minusDays(1), 15, 0))));
        closed.put(ClosureReason.SIN_RESOLVER_A_TIEMPO, saveClosed(false,
                l -> l.closeUnresolved(at(D.plusDays(1), 0, 5))));
        closed.put(ClosureReason.NO_RECOGIDO, saveClosed(true, l -> l.closeNotPickedUp(at(D, 10, 1))));
        closed.put(ClosureReason.CANCELACION_USUARIO, saveClosed(true, l -> l.cancel(student, "   ", at(D, 9, 0))));

        closed.forEach((reason, id) -> assertThat(jdbc.queryForMap(
                "SELECT status, closure_reason, closed_by, closure_note FROM loans WHERE id = ?", id))
                .as(reason.name())
                .containsEntry("status", reason.resultingStatus().name())
                .containsEntry("closure_reason", reason.name()));
        assertThat(jdbc.queryForObject("SELECT closure_note FROM loans WHERE id = ?", String.class,
                closed.get(ClosureReason.RECHAZO_MANUAL))).isEqualTo("Equipo reservado para examen");
        // Cancelacion sin nota: NULL, se muestra "Cancelado por usuario".
        assertThat(jdbc.queryForMap("SELECT closure_note, closed_by FROM loans WHERE id = ?",
                closed.get(ClosureReason.CANCELACION_USUARIO)))
                .containsEntry("closure_note", null).containsEntry("closed_by", student);
        assertThat(jdbc.queryForObject("SELECT closed_by FROM loans WHERE id = ?", Long.class,
                closed.get(ClosureReason.NO_RECOGIDO))).isNull();
    }

    @Test
    void concurrentTransitionsAreDetectedByTheVersion() {
        Long id = loans.saveAndFlush(Loan.request(student, D, D.plusDays(1))).getId();
        Loan first = loans.findById(id).orElseThrow();
        Loan second = loans.findById(id).orElseThrow();

        first.approve(staff, at(D.minusDays(1), 9, 0), at(D, 10, 0));
        loans.saveAndFlush(first);
        second.cancel(student, null, at(D.minusDays(1), 9, 30));

        assertThatThrownBy(() -> loans.saveAndFlush(second)).isInstanceOf(ObjectOptimisticLockingFailureException.class);
        assertThat(jdbc.queryForMap("SELECT status, version FROM loans WHERE id = ?", id))
                .containsEntry("status", "APROBADO").containsEntry("version", 1L);
    }

    @Test
    void lockForUpdateAndLookupsIgnoreSoftDeletedLoans() {
        Long id = loans.saveAndFlush(Loan.request(student, D, D)).getId();
        Optional<Long> locked = tx.execute(s -> loans.findActiveByIdForUpdate(id).map(Loan::getId));
        assertThat(locked).contains(id);

        // Red de seguridad de @SQLDelete: eliminar la entidad es un borrado logico que respeta la version.
        tx.executeWithoutResult(s -> em.remove(em.find(Loan.class, id)));

        Map<String, Object> row = jdbc.queryForMap("SELECT deleted_at, version FROM loans WHERE id = ?", id);
        assertThat(row.get("deleted_at")).isNotNull();
        assertThat(row).containsEntry("version", 1L);
        assertThat(loans.findByIdAndDeletedAtIsNull(id)).isEmpty();
        Optional<Loan> lockedAfterDelete = tx.execute(s -> loans.findActiveByIdForUpdate(id));
        assertThat(lockedAfterDelete).isEmpty();
        // Sin @SQLRestriction: sigue visible por id para el historial y el CSV.
        assertThat(loans.findById(id)).isPresent();
    }

    // ---------------------------------------------------------------- planes de ejecucion

    @Test
    void retentionInboxAndJobQueriesUseTheirIndexes() {
        DriverManagerDataSource isolated = isolatedDatabase("it_loans_plans");
        Flyway.configure().dataSource(isolated).locations("classpath:db/migration").load().migrate();
        JdbcTemplate plans = new JdbcTemplate(isolated);
        seedVolume(plans);
        plans.execute("ANALYZE TABLE users, equipment, loans, loan_items, loan_status_history");
        long firstEquipment = plans.queryForObject("SELECT MIN(id) FROM equipment", Long.class);
        long aStudent = plans.queryForObject("SELECT MIN(id) FROM users WHERE role = 'ESTUDIANTE'", Long.class);
        String equipmentIds = Stream.iterate(firstEquipment, id -> id + 1).limit(12).map(String::valueOf)
                .collect(Collectors.joining(", "));

        // HU-03: unidades retenidas de los equipos de una pagina (readme 3, "Disponibilidad y concurrencia").
        List<Map<String, Object>> retention = plans.queryForList("EXPLAIN SELECT li.equipment_id, SUM(li.quantity) "
                + "FROM loan_items li JOIN loans l ON l.id = li.loan_id "
                + "WHERE li.equipment_id IN (" + equipmentIds + ") AND l.deleted_at IS NULL "
                + "AND l.start_date <= '2031-06-20' "
                + "AND ((l.status = 'APROBADO' AND l.pickup_deadline > '2031-06-10 09:00:00' "
                + "      AND GREATEST(l.end_date, DATE(l.pickup_deadline)) >= '2031-06-14') "
                + "  OR (l.status IN ('ENTREGADO', 'VENCIDO') "
                + "      AND (l.end_date >= '2031-06-14' OR l.end_date < '2031-06-10'))) "
                + "GROUP BY li.equipment_id");
        Map<String, Object> itemsStep = step(retention, "li");
        assertThat(itemsStep).containsEntry("key", "idx_loan_items_equipment_loan");
        assertThat(String.valueOf(itemsStep.get("Extra"))).contains("Using index");
        assertThat(step(retention, "l")).containsEntry("key", "PRIMARY").containsEntry("type", "eq_ref");

        // Bandeja del encargado: solicitudes por resolver ordenadas por inicio, sin ordenar en memoria.
        assertIndexWithoutFilesort(plans, "SELECT l.id FROM loans l WHERE l.status = 'SOLICITADO' "
                + "AND l.start_date >= '2031-09-01' AND l.deleted_at IS NULL ORDER BY l.start_date, l.id LIMIT 20",
                "idx_loans_status_start");
        // Cierre de no recogidos (cada minuto).
        assertIndexWithoutFilesort(plans, "SELECT l.id FROM loans l WHERE l.status = 'APROBADO' "
                + "AND l.pickup_deadline <= '2031-01-20 10:00:00' AND l.deleted_at IS NULL", "idx_loans_status_pickup");
        // Marcado de VENCIDO (00:05).
        assertIndexWithoutFilesort(plans, "SELECT l.id FROM loans l WHERE l.status = 'ENTREGADO' "
                + "AND l.effective_end_date < '2031-01-20' AND l.deleted_at IS NULL", "idx_loans_status_effective_end");
        // Conteo de prestamos en curso del estudiante (RN-04.8, A-12).
        assertIndexWithoutFilesort(plans, "SELECT COUNT(*) FROM loans l WHERE l.student_id = " + aStudent
                + " AND l.deleted_at IS NULL AND ((l.status = 'SOLICITADO' AND l.start_date >= '2031-06-10') "
                + "OR (l.status = 'APROBADO' AND l.pickup_deadline > '2031-06-10 09:00:00') "
                + "OR l.status IN ('ENTREGADO', 'VENCIDO'))", "idx_loans_student_status_start");
        // Linea de tiempo de un prestamo.
        assertIndexWithoutFilesort(plans, "SELECT h.id FROM loan_status_history h WHERE h.loan_id = 1 "
                + "AND h.deleted_at IS NULL ORDER BY h.changed_at, h.id", "idx_loan_status_history_loan_changed");
    }

    // ---------------------------------------------------------------- filas validas de cada estado

    private Map<String, Object> requested() {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("student_id", student);
        row.put("status", "SOLICITADO");
        row.put("start_date", D);
        row.put("end_date", D.plusDays(2));
        return row;
    }

    private Map<String, Object> approved() {
        return with(requested(), "status", "APROBADO", "approved_at", at(D.minusDays(1), 10, 0), "approved_by", staff,
                "pickup_deadline", at(D, 10, 0));
    }

    private Map<String, Object> delivered() {
        return with(approved(), "status", "ENTREGADO", "delivered_at", at(D, 9, 0), "delivered_by", staff);
    }

    private Map<String, Object> returned() {
        return with(delivered(), "status", "DEVUELTO", "returned_at", at(D.plusDays(2), 12, 0), "returned_by", staff);
    }

    private Map<String, Object> rejectedManually(String note) {
        return with(requested(), "status", "RECHAZADO", "closed_at", at(D.minusDays(1), 11, 0), "closed_by", staff,
                "closure_reason", "RECHAZO_MANUAL", "closure_note", note);
    }

    private Map<String, Object> rejectedForRetiredEquipment() {
        return with(requested(), "status", "RECHAZADO", "closed_at", at(D.minusDays(1), 11, 0), "closed_by", staff,
                "closure_reason", "EQUIPO_DADO_DE_BAJA");
    }

    private Map<String, Object> unresolved() {
        return with(requested(), "status", "RECHAZADO", "closed_at", at(D.plusDays(1), 0, 5),
                "closure_reason", "SIN_RESOLVER_A_TIEMPO");
    }

    private Map<String, Object> notPickedUp() {
        return with(approved(), "status", "RECHAZADO", "closed_at", at(D, 10, 0, 30), "closure_reason", "NO_RECOGIDO");
    }

    private Map<String, Object> cancelledRequested(String note) {
        return with(requested(), "status", "CANCELADO", "closed_at", at(D.minusDays(1), 18, 0), "closed_by", student,
                "closure_reason", "CANCELACION_USUARIO", "closure_note", note);
    }

    private Map<String, Object> cancelledApproved(String note) {
        return with(approved(), "status", "CANCELADO", "closed_at", at(D, 9, 30), "closed_by", student,
                "closure_reason", "CANCELACION_USUARIO", "closure_note", note);
    }

    // ---------------------------------------------------------------- utilidades

    /** Aplica una transicion con la entidad y su fila de historial en una transaccion, como hara LoanTransitionService. */
    private Loan transition(Long loanId, java.util.function.Function<Loan, LoanStatusHistory> change) {
        return tx.execute(s -> {
            Loan loan = loans.findActiveByIdForUpdate(loanId).orElseThrow();
            history.save(change.apply(loan));
            return loans.saveAndFlush(loan);
        });
    }

    private Long saveClosed(boolean approveFirst, Consumer<Loan> close) {
        return tx.execute(s -> {
            Loan loan = Loan.request(student, D, D.plusDays(1));
            if (approveFirst) {
                loan.approve(staff, at(D.minusDays(1), 9, 0), at(D, 10, 0));
            }
            close.accept(loan);
            return loans.saveAndFlush(loan).getId();
        });
    }

    private void assertViolates(String expected, Map<String, Object> row) {
        assertThatThrownBy(() -> insertLoan(row)).as(expected + " " + row)
                .isInstanceOf(DataAccessException.class).hasMessageContaining(expected);
    }

    private long insertLoan(Map<String, Object> row) {
        return insert("loans", row);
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

    private static Map<String, Object> with(Map<String, Object> base, Object... keyValues) {
        Map<String, Object> copy = new LinkedHashMap<>(base);
        for (int i = 0; i < keyValues.length; i += 2) {
            copy.put((String) keyValues[i], keyValues[i + 1]);
        }
        return copy;
    }

    private static LocalDateTime at(LocalDate day, int hour, int minute) {
        return day.atTime(LocalTime.of(hour, minute));
    }

    private static LocalDateTime at(LocalDate day, int hour, int minute, int second) {
        return day.atTime(LocalTime.of(hour, minute, second));
    }

    private LocalDate effectiveEndDate(long loanId) {
        return jdbc.queryForObject("SELECT effective_end_date FROM loans WHERE id = ?", LocalDate.class, loanId);
    }

    private long user(String role) {
        String email = "it." + UUID.randomUUID().toString().replace("-", "") + "@institucion.edu";
        return insert("users", Map.of("full_name", "Cuenta " + role, "email", email, "password_hash", "x",
                "role", role));
    }

    private long equipment(int units) {
        Long categoryId = jdbc.queryForObject("SELECT MIN(id) FROM categories", Long.class);
        String code = "IT-L-" + UUID.randomUUID().toString().replace("-", "").substring(0, 16);
        return insert("equipment", Map.of("inventory_code", code, "name", "Equipo " + code, "category_id", categoryId,
                "total_units", units));
    }

    private static String joined(java.util.Collection<Long> ids) {
        return ids.stream().map(String::valueOf).collect(Collectors.joining(", "));
    }

    private Map<String, Map<String, Object>> columns(String table) {
        Map<String, Map<String, Object>> columns = new HashMap<>();
        jdbc.queryForList("SELECT COLUMN_NAME, COLUMN_TYPE, IS_NULLABLE, COLUMN_DEFAULT, EXTRA, GENERATION_EXPRESSION "
                        + "FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ?", table)
                .forEach(row -> columns.put((String) row.get("COLUMN_NAME"), row));
        return columns;
    }

    private static void assertAuditColumns(Map<String, Map<String, Object>> columns) {
        assertColumn(columns, "created_at", "datetime", "NO");
        assertThat(columns.get("created_at").get("COLUMN_DEFAULT")).isEqualTo("CURRENT_TIMESTAMP");
        assertColumn(columns, "updated_at", "datetime", "YES");
        assertThat((String) columns.get("updated_at").get("EXTRA")).containsIgnoringCase("on update CURRENT_TIMESTAMP");
        assertColumn(columns, "deleted_at", "datetime", "YES");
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

    private static void assertIndexWithoutFilesort(JdbcTemplate jdbc, String query, String expectedIndex) {
        Map<String, Object> first = jdbc.queryForList("EXPLAIN " + query).get(0);
        assertThat(first).as(query).containsEntry("key", expectedIndex);
        assertThat(String.valueOf(first.get("type"))).as(query).isIn("ref", "range");
        assertThat(String.valueOf(first.get("Extra"))).as(query).doesNotContain("filesort");
    }

    /**
     * Volumen para que el optimizador elija como en produccion: 60 estudiantes, 200 equipos y 6 000 prestamos
     * repartidos en SOLICITADO, APROBADO, ENTREGADO, DEVUELTO y CANCELADO a lo largo de 2031, con 1 o 2 items cada uno
     * y su fila de creacion en el historial. Todas las filas cumplen los CHECK.
     */
    private static void seedVolume(JdbcTemplate plans) {
        plans.update("""
                INSERT INTO users (full_name, email, password_hash, role)
                WITH RECURSIVE seq (n) AS (SELECT 1 UNION ALL SELECT n + 1 FROM seq WHERE n < 61)
                SELECT CONCAT('Cuenta ', n), CONCAT('vol', n, '@institucion.edu'), 'x',
                       IF(n = 61, 'ENCARGADO', 'ESTUDIANTE')
                FROM seq
                """);
        plans.update("""
                INSERT INTO equipment (inventory_code, name, category_id, total_units)
                WITH RECURSIVE seq (n) AS (SELECT 1 UNION ALL SELECT n + 1 FROM seq WHERE n < 200)
                SELECT CONCAT('VOL-', n), CONCAT('Equipo ', LPAD(n, 3, '0')), (SELECT MIN(id) FROM categories), 5
                FROM seq
                """);
        // 6 000 filas como 100 x 60 (cada CTE recursiva queda bajo cte_max_recursion_depth = 1000).
        plans.update("""
                INSERT INTO loans (student_id, status, start_date, end_date, approved_at, approved_by, pickup_deadline,
                                   delivered_at, delivered_by, returned_at, returned_by, closed_at, closed_by,
                                   closure_reason)
                WITH RECURSIVE a (i) AS (SELECT 0 UNION ALL SELECT i + 1 FROM a WHERE i < 99),
                     b (j) AS (SELECT 0 UNION ALL SELECT j + 1 FROM b WHERE j < 59),
                     seq AS (SELECT i * 60 + j + 1 AS n FROM a CROSS JOIN b),
                     base AS (
                       SELECT n, ELT(1 + n % 5, 'SOLICITADO', 'APROBADO', 'ENTREGADO', 'DEVUELTO', 'CANCELADO') AS st,
                              DATE '2031-01-01' + INTERVAL (n % 360) DAY AS d, n % 7 AS len,
                              (SELECT MIN(id) FROM users WHERE role = 'ESTUDIANTE') + n % 60 AS student,
                              (SELECT MIN(id) FROM users WHERE role = 'ENCARGADO') AS staff
                       FROM seq)
                SELECT student, st, d, d + INTERVAL len DAY,
                       IF(st IN ('APROBADO', 'ENTREGADO', 'DEVUELTO'), TIMESTAMP(d - INTERVAL 1 DAY, '10:00:00'), NULL),
                       IF(st IN ('APROBADO', 'ENTREGADO', 'DEVUELTO'), staff, NULL),
                       IF(st IN ('APROBADO', 'ENTREGADO', 'DEVUELTO'), TIMESTAMP(d, '10:00:00'), NULL),
                       IF(st IN ('ENTREGADO', 'DEVUELTO'), TIMESTAMP(d, '09:00:00'), NULL),
                       IF(st IN ('ENTREGADO', 'DEVUELTO'), staff, NULL),
                       IF(st = 'DEVUELTO', TIMESTAMP(d + INTERVAL len DAY, '12:00:00'), NULL),
                       IF(st = 'DEVUELTO', staff, NULL),
                       IF(st = 'CANCELADO', TIMESTAMP(d - INTERVAL 1 DAY, '18:00:00'), NULL),
                       IF(st = 'CANCELADO', student, NULL),
                       IF(st = 'CANCELADO', 'CANCELACION_USUARIO', NULL)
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
                INSERT INTO loan_status_history (loan_id, from_status, to_status, changed_by, changed_at)
                SELECT id, NULL, 'SOLICITADO', student_id, TIMESTAMP(start_date - INTERVAL 2 DAY, '08:00:00') FROM loans
                """);
        assertThat(Arrays.asList(plans.queryForObject("SELECT COUNT(*) FROM loans", Integer.class),
                plans.queryForObject("SELECT COUNT(DISTINCT status) FROM loans", Integer.class)))
                .containsExactly(6000, 5);
    }
}
