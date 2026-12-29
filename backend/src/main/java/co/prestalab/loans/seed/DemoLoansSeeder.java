package co.prestalab.loans.seed;

import co.prestalab.auth.api.UserDirectoryService;
import co.prestalab.catalog.api.EquipmentCatalogService;
import co.prestalab.loans.api.event.LoanStatusChangedEvent;
import co.prestalab.loans.domain.PickupDeadlinePolicy;
import co.prestalab.loans.domain.ServiceCalendar;
import co.prestalab.shared.config.PrestaLabProperties;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Profile;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Prestamos de demostracion (readme 0.4) solo con el perfil {@code demo} (decision C-1 de la entrega 3; en local {@code dev,demo}): dejan al menos un caso
 * en cada estado y en cada motivo de cierre para probar todas las pantallas sin preparar datos a mano. Las fechas son
 * relativas al dia de arranque (reloj de la institucion) y se insertan directamente con JDBC, solo en tablas de
 * {@code loans}, respetando las restricciones CHECK de {@code V4__loans.sql} (las entidades impiden construir estados
 * pasados). Las cuentas y los equipos se localizan por {@link UserDirectoryService} y
 * {@link EquipmentCatalogService}, nunca leyendo sus tablas.
 *
 * <p>Escenarios por cuenta: {@code estudiante1} puede crear solicitudes (2 en curso); {@code estudiante2} esta en el
 * limite de 3 en curso; {@code estudiante3} tiene un prestamo VENCIDO y no puede solicitar. Se ejecuta despues de
 * {@code DemoAccountsSeeder}, es transaccional (todo o nada) y es idempotente: si las cuentas demo ya tienen
 * prestamos, no hace nada. Publica {@link LoanStatusChangedEvent} por los cierres NO_RECOGIDO y SIN_RESOLVER_A_TIEMPO
 * en la misma transaccion para que {@code notifications} cree sus alertas sin que {@code loans} la conozca.
 */
@Component
@Profile("demo")
@Order(DemoLoansSeeder.ORDER)
public class DemoLoansSeeder implements ApplicationRunner {

    /** Despues de {@code DemoAccountsSeeder} (orden 10). */
    public static final int ORDER = 20;

    private static final Logger log = LoggerFactory.getLogger(DemoLoansSeeder.class);

    private static final String STUDENT_1 = "estudiante1.demo@institucion.edu";
    private static final String STUDENT_2 = "estudiante2.demo@institucion.edu";
    private static final String STUDENT_3 = "estudiante3.demo@institucion.edu";
    private static final String MANAGER_1 = "encargado1.demo@institucion.edu";
    private static final String MANAGER_2 = "encargado2.demo@institucion.edu";
    private static final List<String> ACCOUNT_EMAILS = List.of(STUDENT_1, STUDENT_2, STUDENT_3, MANAGER_1, MANAGER_2);

    private static final List<String> EQUIPMENT_CODES = List.of("DEMO-CMP-001", "DEMO-CMP-002", "DEMO-CMP-003",
            "DEMO-AV-001", "DEMO-AV-002", "DEMO-LAB-001", "DEMO-LAB-002", "DEMO-LAB-003");

    /** Motivos de cierre del sistema que generan alerta (RN-05e.3, RN-05a.11). */
    private static final List<String> ALERTING_REASONS = List.of("NO_RECOGIDO", "SIN_RESOLVER_A_TIEMPO");

    private final JdbcTemplate jdbc;
    private final Clock clock;
    private final UserDirectoryService users;
    private final EquipmentCatalogService catalog;
    private final ApplicationEventPublisher events;
    private final TransactionTemplate transaction;
    private final PickupDeadlinePolicy pickupPolicy;
    private final ServiceCalendar calendar;

    /** Equipos por codigo de inventario (incluye el dado de baja), cargados al inicio de cada siembra. */
    private Map<String, Long> equipmentIds = Map.of();

    public DemoLoansSeeder(JdbcTemplate jdbc, Clock clock, UserDirectoryService users, EquipmentCatalogService catalog,
            ApplicationEventPublisher events, PlatformTransactionManager transactionManager,
            PrestaLabProperties properties) {
        this.jdbc = jdbc;
        this.clock = clock;
        this.users = users;
        this.catalog = catalog;
        this.events = events;
        this.transaction = new TransactionTemplate(transactionManager);
        this.calendar = new ServiceCalendar(properties.serviceHours().start(), properties.serviceHours().end());
        this.pickupPolicy = new PickupDeadlinePolicy(calendar);
    }

    @Override
    public void run(ApplicationArguments args) {
        // Todo o nada: un fallo a medias revierte los prestamos, sus lineas, historiales y alertas.
        transaction.executeWithoutResult(status -> seed());
    }

    private void seed() {
        Map<String, Long> accounts = users.findActiveIdsByEmails(ACCOUNT_EMAILS);
        if (!accounts.keySet().containsAll(ACCOUNT_EMAILS)) {
            log.warn("demo_loans_skipped reason=DEMO_ACCOUNTS_MISSING");
            return;
        }
        Long s1 = accounts.get(STUDENT_1);
        Long s2 = accounts.get(STUDENT_2);
        Long s3 = accounts.get(STUDENT_3);
        Long m1 = accounts.get(MANAGER_1);
        Long m2 = accounts.get(MANAGER_2);
        Integer existing = jdbc.queryForObject(
                "SELECT COUNT(*) FROM loans WHERE student_id IN (?, ?, ?)", Integer.class, s1, s2, s3);
        if (existing != null && existing > 0) {
            log.info("demo_loans_skipped reason=ALREADY_SEEDED");
            return;
        }
        equipmentIds = catalog.findIdsByInventoryCodes(EQUIPMENT_CODES);

        LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS);
        LocalDate d = now.toLocalDate();
        // En la bandeja del encargado (SOLICITADO)
        Loan requested1 = new Loan(s1, "SOLICITADO", d.plusDays(2), d.plusDays(4));
        requested1.item("DEMO-CMP-001", 1);
        save(requested1, h(null, "SOLICITADO", s1, now.minusHours(3)));

        Loan requested2 = new Loan(s2, "SOLICITADO", d.plusDays(1), d.plusDays(1));
        requested2.item("DEMO-AV-002", 1);
        save(requested2, h(null, "SOLICITADO", s2, now.minusHours(2)));

        // Listo para entregar hoy (APROBADO, inicia hoy)
        // Plazo real segun PickupDeadlinePolicy (C-2): vigente al arrancar a cualquier hora.
        Loan approvedToday = new Loan(s1, "APROBADO", d, d.plusDays(2));
        approvedToday.approvedAt = approvalMoment(now, calendar);
        approvedToday.approvedBy = m1;
        approvedToday.pickupDeadline = pickupPolicy.deadline(d, d.plusDays(2), approvedToday.approvedAt);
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

        // Historial: RECHAZADO automatico porque el dia de inicio paso sin resolverse (RN-05a.11)
        Loan unresolved = new Loan(s1, "RECHAZADO", d.minusDays(5), d.minusDays(4));
        unresolved.closedAt = at(d.minusDays(4), 0, 5);
        unresolved.closureReason = "SIN_RESOLVER_A_TIEMPO";
        unresolved.item("DEMO-CMP-002", 1);
        save(unresolved,
                h(null, "SOLICITADO", s1, at(d.minusDays(7), 9, 0)),
                h("SOLICITADO", "RECHAZADO", null, unresolved.closedAt));

        // Historial: RECHAZADO porque el equipo se dio de baja (RN-02b.3); el equipo ya esta dado de baja
        Loan retiredEquipment = new Loan(s2, "RECHAZADO", d.minusDays(2), d.minusDays(1));
        retiredEquipment.closedAt = at(d.minusDays(3), 11, 0);
        retiredEquipment.closedBy = m1;
        retiredEquipment.closureReason = "EQUIPO_DADO_DE_BAJA";
        retiredEquipment.item("DEMO-CMP-003", 1);
        save(retiredEquipment,
                h(null, "SOLICITADO", s2, at(d.minusDays(4), 15, 30)),
                h("SOLICITADO", "RECHAZADO", m1, retiredEquipment.closedAt));

        // Historial: DEVUELTO con unidades en buen estado, DANADO y PERDIDO (RN-05d.1; los totales del catalogo ya
        // vienen con las unidades utiles, asi que no se restan aqui)
        Loan returnedLost = new Loan(s3, "DEVUELTO", d.minusDays(12), d.minusDays(10));
        returnedLost.approvedAt = at(d.minusDays(13), 10, 0);
        returnedLost.approvedBy = m2;
        returnedLost.pickupDeadline = at(d.minusDays(12), 10, 0);
        returnedLost.deliveredAt = at(d.minusDays(12), 9, 0);
        returnedLost.deliveredBy = m2;
        returnedLost.returnedAt = at(d.minusDays(10), 16, 0);
        returnedLost.returnedBy = m2;
        returnedLost.item("DEMO-LAB-001", 3);
        returnedLost.returns.add(new Return("DEMO-LAB-001", "BUENO", 1, null));
        returnedLost.returns.add(new Return("DEMO-LAB-001", "DANADO", 1, "Pantalla del osciloscopio rota por una caída"));
        returnedLost.returns.add(new Return("DEMO-LAB-001", "PERDIDO", 1, "Sonda extraviada al terminar la práctica"));
        save(returnedLost,
                h(null, "SOLICITADO", s3, at(d.minusDays(14), 9, 0)),
                h("SOLICITADO", "APROBADO", m2, returnedLost.approvedAt),
                h("APROBADO", "ENTREGADO", m2, returnedLost.deliveredAt),
                h("ENTREGADO", "DEVUELTO", m2, returnedLost.returnedAt));

        Integer total = jdbc.queryForObject(
                "SELECT COUNT(*) FROM loans WHERE student_id IN (?, ?, ?)", Integer.class, s1, s2, s3);
        log.info("demo_loans_seeded total={}", total);
    }

    /**
     * Instante de aprobacion del prestamo "listo para entregar hoy" (C-2): en horario de servicio, el momento del
     * arranque; antes de abrir, ayer a las 10:00 AM; despues de cerrar, hoy al cierre. Asi {@code PickupDeadlinePolicy}
     * da un plazo posterior al arranque a cualquier hora y la aprobacion nunca queda en el futuro.
     */
    static LocalDateTime approvalMoment(LocalDateTime now, ServiceCalendar calendar) {
        LocalTime time = now.toLocalTime();
        if (time.isBefore(calendar.start())) {
            return at(now.toLocalDate().minusDays(1), 10, 0);
        }
        if (time.isAfter(calendar.end())) {
            return now.toLocalDate().atTime(calendar.end());
        }
        return now.truncatedTo(ChronoUnit.SECONDS);
    }

    private Long equipmentId(String code) {
        Long id = equipmentIds.get(code);
        if (id == null) {
            throw new IllegalStateException("Equipo de demostracion inexistente: " + code);
        }
        return id;
    }

    private static LocalDateTime at(LocalDate date, int hour, int minute) {
        return date.atTime(LocalTime.of(hour, minute));
    }

    private static History h(String from, String to, Long by, LocalDateTime when) {
        return new History(from, to, by, when);
    }

    private long save(Loan loan, History... history) {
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
        if (loan.closureReason != null && ALERTING_REASONS.contains(loan.closureReason)) {
            // Mismo evento que publica LoanTransitionService: notifications crea las alertas dentro de esta transaccion.
            events.publishEvent(new LoanStatusChangedEvent(loanId, loan.studentId,
                    loan.approvedAt == null ? "SOLICITADO" : "APROBADO", loan.status, loan.closureReason, loan.closedBy,
                    loan.closedAt, null));
        }
        return loanId;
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
