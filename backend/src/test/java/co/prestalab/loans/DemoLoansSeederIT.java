package co.prestalab.loans;

import static org.assertj.core.api.Assertions.assertThat;

import co.prestalab.loans.job.DailyLoanReviewJob;
import co.prestalab.loans.seed.DemoLoansSeeder;
import co.prestalab.loans.service.LoanClosureSweepService;
import co.prestalab.support.AbstractMySqlIT;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;

/**
 * PLAB-25: los prestamos de demostracion sembrados al arrancar con el perfil {@code dev} (con cuentas demo), sobre MySQL
 * 8 real y una base propia: asi los conteos son exactos y las demas pruebas, con su reloj de 2031, no los tocan. El
 * arranque ya ejecuto el sembrador; si algun dato violara un CHECK de {@code V4__loans.sql} o {@code V5} el contexto
 * no habria arrancado. La atomicidad se prueba en {@link DemoLoansSeederAtomicityIT}.
 */
@SpringBootTest
@ActiveProfiles({"dev", "demo"})
@TestPropertySource(properties = "prestalab.auth.seed-password=SemillaPrueba2024")
class DemoLoansSeederIT extends AbstractMySqlIT {

    private static final DriverManagerDataSource DATABASE = isolatedDatabase("it_demo_loans");
    private static final String STUDENT_1 = "estudiante1.demo@institucion.edu";
    private static final String STUDENT_2 = "estudiante2.demo@institucion.edu";
    private static final String STUDENT_3 = "estudiante3.demo@institucion.edu";
    private static final String IN_PROGRESS = "('SOLICITADO', 'APROBADO', 'ENTREGADO', 'VENCIDO')";

    /** La unica fuente de datos del contexto es la base propia: sustituye a la del contenedor compartido. */
    @TestConfiguration
    static class IsolatedDatabaseConfig {
        @Bean
        DataSource dataSource() {
            return DATABASE;
        }
    }

    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private DemoLoansSeeder seeder;
    @Autowired
    private LoanClosureSweepService sweep;
    @Autowired
    private DailyLoanReviewJob dailyReview;
    @Autowired
    private Clock clock;

    private int count(String sql, Object... args) {
        return jdbc.queryForObject(sql, Integer.class, args);
    }

    private int inProgressOf(String email) {
        return count("SELECT COUNT(*) FROM loans l JOIN users u ON u.id = l.student_id WHERE u.email = ? "
                + "AND l.status IN " + IN_PROGRESS, email);
    }

    @Test
    void theTestRunsAgainstItsOwnDatabase() {
        assertThat(jdbc.queryForObject("SELECT DATABASE()", String.class)).startsWith("it_demo_loans_");
    }

    @Test
    void startupSeedsFourteenLoansWithHistoryAndEveryRowSatisfiesTheChecks() {
        assertThat(count("SELECT COUNT(*) FROM loans")).isEqualTo(14);
        assertThat(count("SELECT COUNT(*) FROM loans WHERE deleted_at IS NOT NULL")).isZero();
        // Cada prestamo tiene su historial y al menos un equipo.
        assertThat(count("SELECT COUNT(*) FROM loans l WHERE NOT EXISTS (SELECT 1 FROM loan_status_history h "
                + "WHERE h.loan_id = l.id) OR NOT EXISTS (SELECT 1 FROM loan_items i WHERE i.loan_id = l.id)")).isZero();
        // El ultimo cambio del historial coincide con el estado del prestamo.
        assertThat(count("SELECT COUNT(*) FROM loans l WHERE l.status <> (SELECT h.to_status FROM loan_status_history h "
                + "WHERE h.loan_id = l.id ORDER BY h.changed_at DESC, h.id DESC LIMIT 1)")).isZero();
    }

    @Test
    void thereIsAtLeastOneLoanInEveryStatusEveryClosureReasonAndEveryReturnCondition() {
        assertThat(jdbc.queryForList("SELECT DISTINCT status FROM loans", String.class)).containsExactlyInAnyOrder(
                "SOLICITADO", "APROBADO", "ENTREGADO", "VENCIDO", "DEVUELTO", "RECHAZADO", "CANCELADO");
        assertThat(jdbc.queryForList("SELECT DISTINCT closure_reason FROM loans WHERE closure_reason IS NOT NULL",
                String.class)).containsExactlyInAnyOrder("RECHAZO_MANUAL", "EQUIPO_DADO_DE_BAJA",
                "SIN_RESOLVER_A_TIEMPO", "NO_RECOGIDO", "CANCELACION_USUARIO");
        assertThat(jdbc.queryForList("SELECT DISTINCT item_condition FROM loan_item_returns", String.class))
                .containsExactlyInAnyOrder("BUENO", "CON_DESPERFECTOS", "DANADO", "PERDIDO");
    }

    @Test
    void historicalLoansBelongToTheExpectedStudentsAndKeepTheCurrentScenariosIntact() {
        assertThat(jdbc.queryForObject("SELECT u.email FROM loans l JOIN users u ON u.id = l.student_id "
                + "WHERE l.closure_reason = 'SIN_RESOLVER_A_TIEMPO'", String.class)).isEqualTo(STUDENT_1);
        assertThat(jdbc.queryForObject("SELECT u.email FROM loans l JOIN users u ON u.id = l.student_id "
                + "WHERE l.closure_reason = 'EQUIPO_DADO_DE_BAJA'", String.class)).isEqualTo(STUDENT_2);
        assertThat(jdbc.queryForObject("SELECT u.email FROM loans l JOIN users u ON u.id = l.student_id "
                + "JOIN loan_items i ON i.loan_id = l.id JOIN loan_item_returns r ON r.loan_item_id = i.id "
                + "WHERE r.item_condition = 'PERDIDO'", String.class)).isEqualTo(STUDENT_3);
        assertThat(count("SELECT COUNT(*) FROM loans l JOIN loan_items i ON i.loan_id = l.id JOIN loan_item_returns r "
                + "ON r.loan_item_id = i.id WHERE l.status = 'DEVUELTO' AND r.item_condition = 'DANADO'")).isEqualTo(1);
        // El prestamo "dado de baja" apunta a un equipo que ya esta dado de baja.
        assertThat(jdbc.queryForObject("SELECT e.deleted_at IS NOT NULL FROM loans l JOIN loan_items i ON i.loan_id = l.id "
                + "JOIN equipment e ON e.id = i.equipment_id WHERE l.closure_reason = 'EQUIPO_DADO_DE_BAJA'",
                Boolean.class)).isTrue();
    }

    @Test
    void noStudentExceedsTheLimitOfThreeInProgressAndEachAccountKeepsItsScenario() {
        assertThat(inProgressOf(STUDENT_1)).isEqualTo(2);
        assertThat(inProgressOf(STUDENT_2)).isEqualTo(3);
        assertThat(inProgressOf(STUDENT_3)).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM loans l JOIN users u ON u.id = l.student_id WHERE l.status = 'VENCIDO' "
                + "AND u.email = ?", STUDENT_3)).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM (SELECT student_id FROM loans WHERE status IN " + IN_PROGRESS
                + " GROUP BY student_id HAVING COUNT(*) > 3) t")).isZero();
    }

    @Test
    void unitsHeldByLoansNeverExceedTheTotalOfEachEquipment() {
        List<Map<String, Object>> over = jdbc.queryForList("SELECT e.inventory_code, e.total_units, SUM(i.quantity) AS held "
                + "FROM loan_items i JOIN loans l ON l.id = i.loan_id JOIN equipment e ON e.id = i.equipment_id "
                + "WHERE l.status IN ('APROBADO', 'ENTREGADO', 'VENCIDO') GROUP BY e.id, e.inventory_code, e.total_units "
                + "HAVING SUM(i.quantity) > e.total_units");
        assertThat(over).isEmpty();
    }

    @Test
    void approvedForTodayHasARealPickupDeadlineStillInTheFuture() {
        Map<String, Object> row = jdbc.queryForMap("SELECT l.approved_at, l.pickup_deadline, l.start_date FROM loans l "
                + "JOIN users u ON u.id = l.student_id WHERE u.email = ? AND l.status = 'APROBADO'", STUDENT_1);
        LocalDateTime now = LocalDateTime.now(clock);

        assertThat((LocalDateTime) row.get("pickup_deadline")).isAfter(now);
        assertThat((LocalDateTime) row.get("approved_at")).isBeforeOrEqualTo(now);
        assertThat(row.get("start_date").toString()).isEqualTo(now.toLocalDate().toString());
    }

    @Test
    void closuresBySystemCreateTheirAlertsInTheSameTransaction() {
        // NO_RECOGIDO: titular y los dos encargados; SIN_RESOLVER_A_TIEMPO: solo el titular. Sin alerta para los demas.
        assertThat(count("SELECT COUNT(*) FROM notifications n JOIN loans l ON l.id = n.loan_id "
                + "WHERE l.closure_reason = 'NO_RECOGIDO' AND n.notification_type = 'NO_RECOGIDO'")).isEqualTo(3);
        assertThat(jdbc.queryForList("SELECT u.email FROM notifications n JOIN loans l ON l.id = n.loan_id "
                + "JOIN users u ON u.id = n.recipient_id WHERE l.closure_reason = 'SIN_RESOLVER_A_TIEMPO' "
                + "AND n.notification_type = 'SIN_RESOLVER_A_TIEMPO'", String.class)).containsExactly(STUDENT_1);
        assertThat(count("SELECT COUNT(*) FROM notifications")).isEqualTo(4);
    }

    @Test
    void runningTheSeederAgainDuplicatesNothing() {
        int loans = count("SELECT COUNT(*) FROM loans");
        int items = count("SELECT COUNT(*) FROM loan_items");
        int history = count("SELECT COUNT(*) FROM loan_status_history");
        int returns = count("SELECT COUNT(*) FROM loan_item_returns");
        int alerts = count("SELECT COUNT(*) FROM notifications");

        seeder.run(new DefaultApplicationArguments());
        seeder.run(new DefaultApplicationArguments());

        assertThat(count("SELECT COUNT(*) FROM loans")).isEqualTo(loans);
        assertThat(count("SELECT COUNT(*) FROM loan_items")).isEqualTo(items);
        assertThat(count("SELECT COUNT(*) FROM loan_status_history")).isEqualTo(history);
        assertThat(count("SELECT COUNT(*) FROM loan_item_returns")).isEqualTo(returns);
        assertThat(count("SELECT COUNT(*) FROM notifications")).isEqualTo(alerts);
    }

    @Test
    void theDailyReviewAndThePickupSweepRightAfterSeedingCloseNothing() {
        LocalDateTime now = LocalDateTime.now(clock);
        Map<String, Integer> before = statusCounts();

        assertThat(sweep.closeUnresolved(now)).isZero();
        assertThat(sweep.closeNotPickedUp(now)).isZero();
        dailyReview.run(clock.instant());

        assertThat(statusCounts()).isEqualTo(before);
        assertThat(count("SELECT COUNT(*) FROM notifications")).isEqualTo(4);
    }

    private Map<String, Integer> statusCounts() {
        Map<String, Integer> counts = new java.util.TreeMap<>();
        jdbc.query("SELECT status, COUNT(*) AS n FROM loans GROUP BY status",
                rs -> {
                    counts.put(rs.getString("status"), rs.getInt("n"));
                });
        return counts;
    }
}
