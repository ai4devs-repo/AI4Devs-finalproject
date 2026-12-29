package co.prestalab.loans.seed;

import java.sql.PreparedStatement;
import java.sql.Statement;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Component;

/**
 * Prestamos de demostracion (readme 0.4) solo con el perfil {@code demo}: dejan al menos un caso en cada estado para
 * probar todas las pantallas sin preparar datos a mano. Las fechas son relativas al dia de arranque (reloj de la
 * institucion) y se insertan directamente, respetando las restricciones CHECK de {@code V4__loans.sql}.
 *
 * <p>Escenarios por cuenta: {@code estudiante1} puede crear solicitudes (2 en curso); {@code estudiante2} esta en el
 * limite de 3 en curso; {@code estudiante3} tiene un prestamo VENCIDO y no puede solicitar. Se ejecuta despues de
 * {@code DemoAccountsSeeder} y es idempotente: si las cuentas demo ya tienen prestamos, no hace nada.
 */
@Component
@Profile("demo")
@Order(DemoLoansSeeder.ORDER)
@RequiredArgsConstructor
public class DemoLoansSeeder implements ApplicationRunner {

    /** Despues de {@code DemoAccountsSeeder} (orden 10). */
    public static final int ORDER = 20;

    private static final Logger log = LoggerFactory.getLogger(DemoLoansSeeder.class);

    private static final String STUDENT_1 = "estudiante1.demo@institucion.edu";
    private static final String STUDENT_2 = "estudiante2.demo@institucion.edu";
    private static final String STUDENT_3 = "estudiante3.demo@institucion.edu";
    private static final String MANAGER_1 = "encargado1.demo@institucion.edu";
    private static final String MANAGER_2 = "encargado2.demo@institucion.edu";

    private final JdbcTemplate jdbc;
    private final Clock clock;

    @Override
    public void run(ApplicationArguments args) {
        Long s1 = userId(STUDENT_1);
        Long s2 = userId(STUDENT_2);
        Long s3 = userId(STUDENT_3);
        Long m1 = userId(MANAGER_1);
        Long m2 = userId(MANAGER_2);
        if (s1 == null || s2 == null || s3 == null || m1 == null || m2 == null) {
            log.warn("demo_loans_skipped reason=DEMO_ACCOUNTS_MISSING");
            return;
        }
        Integer existing = jdbc.queryForObject(
                "SELECT COUNT(*) FROM loans WHERE student_id IN (?, ?, ?)", Integer.class, s1, s2, s3);
        if (existing != null && existing > 0) {
            log.info("demo_loans_skipped reason=ALREADY_SEEDED");
            return;
        }

        LocalDate d = LocalDate.now(clock);
        LocalDateTime now = LocalDateTime.now(clock);

        // En la bandeja del encargado (SOLICITADO)
        Loan requested1 = new Loan(s1, "SOLICITADO", d.plusDays(2), d.plusDays(4));
        requested1.item("DEMO-CMP-001", 1);
        save(requested1, h(null, "SOLICITADO", s1, now.minusHours(3)));

        Loan requested2 = new Loan(s2, "SOLICITADO", d.plusDays(1), d.plusDays(1));
        requested2.item("DEMO-AV-002", 1);
        save(requested2, h(null, "SOLICITADO", s2, now.minusHours(2)));

        // Listo para entregar hoy (APROBADO, inicia hoy)
        Loan approvedToday = new Loan(s1, "APROBADO", d, d.plusDays(2));
        approvedToday.approvedAt = at(d.minusDays(1), 10, 0);
        approvedToday.approvedBy = m1;
        approvedToday.pickupDeadline = at(d.plusDays(1), 10, 0);
        approvedToday.item("DEMO-AV-001", 1);
        save(approvedToday,
                h(null, "SOLICITADO", s1, at(d.minusDays(2), 9, 0)),
                h("SOLICITADO", "APROBADO", m1, approvedToday.approvedAt));

        // Aprobado para manana (se puede cancelar)
        Loan approvedTomorrow = new Loan(s2, "APROBADO", d.plusDays(1), d.plusDays(3));
        approvedTomorrow.approvedAt = at(d.minusDays(1), 11, 0);
        approvedTomorrow.approvedBy = m1;
        approvedTomorrow.pickupDeadline = at(d.plusDays(1), 10, 0);
        approvedTomorrow.item("DEMO-LAB-003", 1);
        save(approvedTomorrow,
                h(null, "SOLICITADO", s2, at(d.minusDays(2), 16, 0)),
                h("SOLICITADO", "APROBADO", m1, approvedTomorrow.approvedAt));

        // Para registrar la devolucion (ENTREGADO)
        Loan delivered = new Loan(s2, "ENTREGADO", d.minusDays(1), d.plusDays(2));
        delivered.approvedAt = at(d.minusDays(2), 15, 0);
        delivered.approvedBy = m1;
        delivered.pickupDeadline = at(d.minusDays(1), 10, 0);
        delivered.deliveredAt = at(d.minusDays(1), 9, 0);
        delivered.deliveredBy = m1;
        delivered.item("DEMO-CMP-001", 2);
        save(delivered,
                h(null, "SOLICITADO", s2, at(d.minusDays(3), 10, 0)),
                h("SOLICITADO", "APROBADO", m1, delivered.approvedAt),
                h("APROBADO", "ENTREGADO", m1, delivered.deliveredAt));

        // Bloquea nuevas solicitudes del estudiante (VENCIDO)
        Loan overdue = new Loan(s3, "VENCIDO", d.minusDays(4), d.minusDays(1));
        overdue.approvedAt = at(d.minusDays(5), 10, 0);
        overdue.approvedBy = m2;
        overdue.pickupDeadline = at(d.minusDays(4), 10, 0);
        overdue.deliveredAt = at(d.minusDays(4), 9, 0);
        overdue.deliveredBy = m2;
        overdue.item("DEMO-LAB-002", 1);
        save(overdue,
                h(null, "SOLICITADO", s3, at(d.minusDays(6), 9, 30)),
                h("SOLICITADO", "APROBADO", m2, overdue.approvedAt),
                h("APROBADO", "ENTREGADO", m2, overdue.deliveredAt),
                h("ENTREGADO", "VENCIDO", null, at(d, 0, 5)));

        // Historial: DEVUELTO en buen estado
        Loan returnedGood = new Loan(s1, "DEVUELTO", d.minusDays(6), d.minusDays(4));
        returnedGood.approvedAt = at(d.minusDays(7), 10, 0);
        returnedGood.approvedBy = m1;
        returnedGood.pickupDeadline = at(d.minusDays(6), 10, 0);
        returnedGood.deliveredAt = at(d.minusDays(6), 9, 0);
        returnedGood.deliveredBy = m1;
        returnedGood.returnedAt = at(d.minusDays(4), 16, 0);
        returnedGood.returnedBy = m1;
        returnedGood.item("DEMO-CMP-002", 1);
        returnedGood.returns.add(new Return("DEMO-CMP-002", "BUENO", 1, null));
        save(returnedGood,
                h(null, "SOLICITADO", s1, at(d.minusDays(8), 9, 0)),
                h("SOLICITADO", "APROBADO", m1, returnedGood.approvedAt),
                h("APROBADO", "ENTREGADO", m1, returnedGood.deliveredAt),
                h("ENTREGADO", "DEVUELTO", m1, returnedGood.returnedAt));

        // Historial: DEVUELTO con desperfectos
        Loan returnedDamaged = new Loan(s2, "DEVUELTO", d.minusDays(8), d.minusDays(7));
        returnedDamaged.approvedAt = at(d.minusDays(9), 11, 0);
        returnedDamaged.approvedBy = m2;
        returnedDamaged.pickupDeadline = at(d.minusDays(8), 10, 0);
        returnedDamaged.deliveredAt = at(d.minusDays(8), 9, 0);
        returnedDamaged.deliveredBy = m2;
        returnedDamaged.returnedAt = at(d.minusDays(7), 15, 30);
        returnedDamaged.returnedBy = m2;
        returnedDamaged.item("DEMO-LAB-001", 1);
        returnedDamaged.returns.add(
                new Return("DEMO-LAB-001", "CON_DESPERFECTOS", 1, "Sonda del canal 2 con el cable pelado"));
        save(returnedDamaged,
                h(null, "SOLICITADO", s2, at(d.minusDays(10), 14, 0)),
                h("SOLICITADO", "APROBADO", m2, returnedDamaged.approvedAt),
                h("APROBADO", "ENTREGADO", m2, returnedDamaged.deliveredAt),
                h("ENTREGADO", "DEVUELTO", m2, returnedDamaged.returnedAt));

        // Historial: RECHAZADO por el encargado
        Loan rejected = new Loan(s1, "RECHAZADO", d.minusDays(2), d.minusDays(1));
        rejected.closedAt = at(d.minusDays(3), 11, 0);
        rejected.closedBy = m1;
        rejected.closureReason = "RECHAZO_MANUAL";
        rejected.closureNote = "Equipo reservado para una práctica de laboratorio";
        rejected.item("DEMO-AV-001", 1);
        save(rejected,
                h(null, "SOLICITADO", s1, at(d.minusDays(4), 15, 0)),
                h("SOLICITADO", "RECHAZADO", m1, rejected.closedAt));

        // Historial: CANCELADO por el estudiante
        Loan cancelled = new Loan(s2, "CANCELADO", d.minusDays(1), d);
        cancelled.closedAt = at(d.minusDays(2), 14, 0);
        cancelled.closedBy = s2;
        cancelled.closureReason = "CANCELACION_USUARIO";
        cancelled.item("DEMO-AV-001", 1);
        save(cancelled,
                h(null, "SOLICITADO", s2, at(d.minusDays(3), 9, 0)),
                h("SOLICITADO", "CANCELADO", s2, cancelled.closedAt));

        // Historial: RECHAZADO automatico por no recogerlo a tiempo
        Loan notPickedUp = new Loan(s3, "RECHAZADO", d.minusDays(7), d.minusDays(6));
        notPickedUp.approvedAt = at(d.minusDays(8), 10, 0);
        notPickedUp.approvedBy = m2;
        notPickedUp.pickupDeadline = at(d.minusDays(7), 10, 0);
        notPickedUp.closedAt = at(d.minusDays(7), 10, 5);
        notPickedUp.closureReason = "NO_RECOGIDO";
        notPickedUp.item("DEMO-LAB-003", 1);
        save(notPickedUp,
                h(null, "SOLICITADO", s3, at(d.minusDays(9), 9, 0)),
                h("SOLICITADO", "APROBADO", m2, notPickedUp.approvedAt),
                h("APROBADO", "RECHAZADO", null, notPickedUp.closedAt));

        log.info("demo_loans_seeded total=11");
    }

    private Long userId(String email) {
        List<Long> ids = jdbc.queryForList(
                "SELECT id FROM users WHERE email = ? AND deleted_at IS NULL", Long.class, email);
        return ids.isEmpty() ? null : ids.get(0);
    }

    private Long equipmentId(String code) {
        List<Long> ids = jdbc.queryForList(
                "SELECT id FROM equipment WHERE inventory_code = ? AND deleted_at IS NULL", Long.class, code);
        if (ids.isEmpty()) {
            throw new IllegalStateException("Equipo de demostracion inexistente: " + code);
        }
        return ids.get(0);
    }

    private static LocalDateTime at(LocalDate date, int hour, int minute) {
        return date.atTime(LocalTime.of(hour, minute));
    }

    private static History h(String from, String to, Long by, LocalDateTime when) {
        return new History(from, to, by, when);
    }

    private void save(Loan loan, History... history) {
        GeneratedKeyHolder keys = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            PreparedStatement ps = connection.prepareStatement(
                    "INSERT INTO loans (student_id, status, start_date, end_date, approved_at, approved_by,"
                            + " pickup_deadline, delivered_at, delivered_by, returned_at, returned_by, closed_at,"
                            + " closed_by, closure_reason, closure_note)"
                            + " VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                    Statement.RETURN_GENERATED_KEYS);
            Object[] values = {loan.studentId, loan.status, loan.startDate, loan.endDate, loan.approvedAt,
                    loan.approvedBy, loan.pickupDeadline, loan.deliveredAt, loan.deliveredBy, loan.returnedAt,
                    loan.returnedBy, loan.closedAt, loan.closedBy, loan.closureReason, loan.closureNote};
            for (int i = 0; i < values.length; i++) {
                ps.setObject(i + 1, values[i]);
            }
            return ps;
        }, keys);
        long loanId = keys.getKey().longValue();

        for (Item item : loan.items) {
            jdbc.update("INSERT INTO loan_items (loan_id, equipment_id, quantity) VALUES (?, ?, ?)",
                    loanId, equipmentId(item.code), item.quantity);
        }
        for (Return ret : loan.returns) {
            jdbc.update("INSERT INTO loan_item_returns (loan_item_id, item_condition, quantity, notes)"
                            + " SELECT li.id, ?, ?, ? FROM loan_items li WHERE li.loan_id = ? AND li.equipment_id = ?",
                    ret.condition, ret.quantity, ret.notes, loanId, equipmentId(ret.code));
        }
        for (History entry : history) {
            jdbc.update("INSERT INTO loan_status_history (loan_id, from_status, to_status, changed_by, changed_at)"
                            + " VALUES (?, ?, ?, ?, ?)",
                    loanId, entry.from, entry.to, entry.by, entry.when);
        }
    }

    /** Prestamo a insertar; los campos opcionales se rellenan segun el estado. */
    private static final class Loan {
        final Long studentId;
        final String status;
        final LocalDate startDate;
        final LocalDate endDate;
        LocalDateTime approvedAt;
        Long approvedBy;
        LocalDateTime pickupDeadline;
        LocalDateTime deliveredAt;
        Long deliveredBy;
        LocalDateTime returnedAt;
        Long returnedBy;
        LocalDateTime closedAt;
        Long closedBy;
        String closureReason;
        String closureNote;
        final List<Item> items = new java.util.ArrayList<>();
        final List<Return> returns = new java.util.ArrayList<>();

        Loan(Long studentId, String status, LocalDate startDate, LocalDate endDate) {
            this.studentId = studentId;
            this.status = status;
            this.startDate = startDate;
            this.endDate = endDate;
        }

        void item(String code, int quantity) {
            items.add(new Item(code, quantity));
        }
    }

    private record Item(String code, int quantity) {}

    private record Return(String code, String condition, int quantity, String notes) {}

    private record History(String from, String to, Long by, LocalDateTime when) {}
}
