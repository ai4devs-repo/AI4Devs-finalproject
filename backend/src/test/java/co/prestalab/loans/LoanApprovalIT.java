package co.prestalab.loans;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import co.prestalab.catalog.api.EquipmentUsageService;
import co.prestalab.loans.api.event.LoanStatusChangedEvent;
import co.prestalab.shared.security.Role;
import co.prestalab.support.MutableClock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.test.web.servlet.ResultActions;

/**
 * PLAB-67 (HU-05a) con MySQL 8 real: los 18 escenarios de la historia, los permisos, la bandeja, el UPDATE condicional
 * por estado, el historial y el evento. Hoy es el 10 de junio de 2031 a las 09:00; cada prueba que mueve el reloj lo
 * hace antes de iniciar sesion (el access token dura 15 minutos del mismo reloj) y se restablece al terminar.
 */
@RecordApplicationEvents
class LoanApprovalIT extends AbstractLoanIT {

    private static final String PENDING_MESSAGE = "Solo se resuelven solicitudes pendientes";

    @Autowired
    private MutableClock clock;
    @Autowired
    private EquipmentUsageService usage;
    @Autowired
    private ApplicationEvents events;

    @AfterEach
    void restoreClock() {
        clock.set(NOW.atZone(BOGOTA).toInstant());
    }

    private void at(LocalDateTime local) {
        clock.set(local.atZone(BOGOTA).toInstant());
    }

    private void at(LocalTime time) {
        at(TODAY.atTime(time));
    }

    private Account staff() throws Exception {
        return account(Role.ENCARGADO);
    }

    private ResultActions approve(Account account, long loanId) throws Exception {
        return mvc.perform(as(post("/api/loans/" + loanId + "/approval"), account));
    }

    private ResultActions reject(Account account, long loanId, String reason) throws Exception {
        return mvc.perform(as(post("/api/loans/" + loanId + "/rejection").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("reason", reason))), account));
    }

    private ResultActions rejectBody(Account account, long loanId, String body) throws Exception {
        return mvc.perform(as(post("/api/loans/" + loanId + "/rejection").contentType(MediaType.APPLICATION_JSON)
                .content(body), account));
    }

    private long pendingLoan(long studentId, long equipmentId, int quantity, LocalDate start, LocalDate end) {
        return loan(studentId, equipmentId, quantity, "SOLICITADO", start, end, null);
    }

    private String statusOf(long loanId) {
        return jdbc.queryForObject("SELECT status FROM loans WHERE id = ?", String.class, loanId);
    }

    private long historyCount(long loanId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM loan_status_history WHERE loan_id = ?", Long.class, loanId);
    }

    // ---------------------------------------------------------------- escenario 1 y 18: aprobar

    @Test
    void scenario1ApprovingRetainsTheUnitsAndRegistersWhoAndWhen() throws Exception {
        Account encargado = staff();
        long id = equipment("Camara " + unique(), 3);
        long loanId = pendingLoan(student().id(), id, 2, day(2), day(4));

        // El prestamo sembrado por SQL no tiene la fila de creacion: el historial solo trae la transicion de la aprobacion.
        approve(encargado, loanId).andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(loanId))
                .andExpect(jsonPath("$.status").value("APROBADO"))
                .andExpect(jsonPath("$.approvedAt").value("2031-06-10T09:00:00-05:00"))
                // aprobada antes del inicio: el plazo cuenta desde las 8:00 AM del dia de inicio
                .andExpect(jsonPath("$.pickupDeadline").value("2031-06-12T10:00:00-05:00"))
                .andExpect(jsonPath("$.closureNote").value(nullValue()))
                .andExpect(jsonPath("$.statusHistory", hasSize(1)))
                .andExpect(jsonPath("$.statusHistory[0].fromStatus").value("SOLICITADO"))
                .andExpect(jsonPath("$.statusHistory[0].toStatus").value("APROBADO"))
                .andExpect(jsonPath("$.statusHistory[0].changedBy").value("Cuenta ENCARGADO"))
                .andExpect(jsonPath("$.statusHistory[0].changedAt").value("2031-06-10T09:00:00-05:00"));

        Map<String, Object> row = jdbc.queryForMap("SELECT status, approved_by, approved_at, pickup_deadline, version "
                + "FROM loans WHERE id = ?", loanId);
        assertThat(row.get("status")).isEqualTo("APROBADO");
        assertThat(row.get("approved_by")).isEqualTo(encargado.id());
        assertThat(row.get("approved_at")).isEqualTo(NOW);
        assertThat(row.get("pickup_deadline")).isEqualTo(day(2).atTime(10, 0));
        assertThat(((Number) row.get("version")).longValue()).isEqualTo(1L);
        // La disponibilidad del rango baja a 1 unidad (3 totales - 2 retenidas).
        assertThat(usage.retainedUnits(id, day(2), day(4))).isEqualTo(2);
        assertThat(historyCount(loanId)).isEqualTo(1);
    }

    @Test
    void approvingPublishesTheStatusChangedEventWithTheApprover() throws Exception {
        Account encargado = staff();
        long id = equipment("Camara evento " + unique(), 3);
        Account ana = student();
        long loanId = pendingLoan(ana.id(), id, 1, day(2), day(3));

        approve(encargado, loanId).andExpect(status().isOk());

        assertThat(events.stream(LoanStatusChangedEvent.class).filter(e -> e.loanId() == loanId).toList())
                .singleElement().satisfies(event -> {
                    assertThat(event.fromStatus()).isEqualTo("SOLICITADO");
                    assertThat(event.toStatus()).isEqualTo("APROBADO");
                    assertThat(event.studentId()).isEqualTo(ana.id());
                    assertThat(event.actorId()).isEqualTo(encargado.id());
                    assertThat(event.changedAt()).isEqualTo(NOW);
                    assertThat(event.closureReason()).isNull();
                });
    }

    @Test
    void anAdminCanApproveAndTheOwnerSeesTheDeadlineInTheirLoan() throws Exception {
        Account admin = account(Role.ADMIN);
        Account ana = student();
        long id = equipment("Camara admin " + unique(), 3);
        long loanId = pendingLoan(ana.id(), id, 1, day(1), day(2));

        approve(admin, loanId).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("APROBADO"));

        mvc.perform(as(get("/api/loans/" + loanId), ana)).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("APROBADO"))
                .andExpect(jsonPath("$.pickupDeadline").value("2031-06-11T10:00:00-05:00"));
    }

    @Test
    void scenario12ApprovingAtFivePmSharpIsAllowed() throws Exception {
        at(LocalTime.of(17, 0));
        Account encargado = staff();
        long id = equipment("Camara 5pm " + unique(), 3);
        long loanId = pendingLoan(student().id(), id, 1, day(1), day(2));

        approve(encargado, loanId).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("APROBADO"))
                // aprobada antes del inicio: sigue contando desde las 8:00 AM del dia de inicio
                .andExpect(jsonPath("$.pickupDeadline").value("2031-06-11T10:00:00-05:00"));
    }

    @Test
    void approvingTodayAStartingTodayRequestCountsTwoServiceHoursFromTheApproval() throws Exception {
        Account encargado = staff();
        long id = equipment("Camara hoy " + unique(), 3);
        long loanId = pendingLoan(student().id(), id, 1, day(0), day(2));

        approve(encargado, loanId).andExpect(status().isOk())
                .andExpect(jsonPath("$.pickupDeadline").value("2031-06-10T11:00:00-05:00"));
    }

    @Test
    void lateApprovalAtFourPmOfAMultiDayRequestContinuesOnTheNextServiceDay() throws Exception {
        at(LocalTime.of(16, 0));
        Account encargado = staff();
        long id = equipment("Camara tarde " + unique(), 3);
        long loanId = pendingLoan(student().id(), id, 1, day(0), day(2));

        approve(encargado, loanId).andExpect(status().isOk())
                .andExpect(jsonPath("$.pickupDeadline").value("2031-06-11T09:00:00-05:00"));
    }

    // ---------------------------------------------------------------- escenarios 14, 15, 17, 18: plazo de 1 dia

    @Test
    void scenario14AOneDayLoanApprovedAtThreeOhOneHasDeadlineTenAmOfTheNextDay() throws Exception {
        at(LocalTime.of(15, 1));
        Account encargado = staff();
        long id = equipment("Camara 1d " + unique(), 3);
        long loanId = pendingLoan(student().id(), id, 1, day(0), day(0));

        approve(encargado, loanId).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("APROBADO"))
                .andExpect(jsonPath("$.pickupDeadline").value("2031-06-11T10:00:00-05:00"));
    }

    @Test
    void scenario15AOneDayLoanApprovedAtFivePmHasDeadlineTenAmOfTheNextDay() throws Exception {
        at(LocalTime.of(17, 0));
        Account encargado = staff();
        long id = equipment("Camara 1d 5pm " + unique(), 3);
        long loanId = pendingLoan(student().id(), id, 1, day(0), day(0));

        approve(encargado, loanId).andExpect(status().isOk())
                .andExpect(jsonPath("$.pickupDeadline").value("2031-06-11T10:00:00-05:00"));
    }

    @Test
    void aOneDayLoanApprovedAtThreePmSharpHasDeadlineFivePm() throws Exception {
        at(LocalTime.of(15, 0));
        Account encargado = staff();
        long id = equipment("Camara 1d 3pm " + unique(), 3);
        long loanId = pendingLoan(student().id(), id, 1, day(0), day(0));

        approve(encargado, loanId).andExpect(status().isOk())
                .andExpect(jsonPath("$.pickupDeadline").value("2031-06-10T17:00:00-05:00"));
    }

    @Test
    void scenario17TheLateOneDayApprovalCrossingIntoTheNextDayCollidesWithTheNextDayLoan() throws Exception {
        at(LocalTime.of(17, 0));
        Account encargado = staff();
        long id = equipment("Camara unica 17 " + unique(), 1);
        approved(student().id(), id, 1, day(1), day(1));
        long a = pendingLoan(student().id(), id, 1, day(0), day(0));

        approve(encargado, a).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INSUFFICIENT_UNITS"))
                .andExpect(jsonPath("$.detail").value("Unidades insuficientes"))
                .andExpect(jsonPath("$.items[0].equipmentId").value(id))
                .andExpect(jsonPath("$.items[0].requested").value(1))
                .andExpect(jsonPath("$.items[0].available").value(0));

        assertThat(statusOf(a)).isEqualTo("SOLICITADO");
    }

    @Test
    void scenario18TheEarlyOneDayApprovalWithADeadlineOnTheSameDayDoesNotCollide() throws Exception {
        at(LocalTime.of(15, 0));
        Account encargado = staff();
        long id = equipment("Camara unica 15 " + unique(), 1);
        approved(student().id(), id, 1, day(1), day(1));
        long a = pendingLoan(student().id(), id, 1, day(0), day(0));

        approve(encargado, a).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("APROBADO"))
                .andExpect(jsonPath("$.pickupDeadline").value("2031-06-10T17:00:00-05:00"));
    }

    // ---------------------------------------------------------------- escenarios 4 y 5: unidades

    @Test
    void scenario4TheLastUnitAlreadyApprovedToAnotherLoanBlocksTheSecond() throws Exception {
        Account encargado = staff();
        long id = equipment("Ultima unidad " + unique(), 1);
        long a = approved(student().id(), id, 1, day(3), day(4));
        long b = pendingLoan(student().id(), id, 1, day(3), day(4));

        approve(encargado, b).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INSUFFICIENT_UNITS"))
                .andExpect(jsonPath("$.detail").value("Unidades insuficientes"))
                .andExpect(jsonPath("$.instance").value("/api/loans/" + b + "/approval"))
                .andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].available").value(0));

        assertThat(statusOf(b)).isEqualTo("SOLICITADO");
        assertThat(statusOf(a)).isEqualTo("APROBADO");
        assertThat(historyCount(b)).isZero();
    }

    @Test
    void scenario5UnitsCommittedByOtherApprovalsBlockARequestForTwo() throws Exception {
        Account encargado = staff();
        long id = equipment("Equipo de tres " + unique(), 3);
        approved(student().id(), id, 1, day(3), day(4));
        approved(student().id(), id, 1, day(2), day(5));
        long b = pendingLoan(student().id(), id, 2, day(3), day(4));

        approve(encargado, b).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INSUFFICIENT_UNITS"))
                .andExpect(jsonPath("$.items[0].requested").value(2))
                .andExpect(jsonPath("$.items[0].available").value(1));

        assertThat(statusOf(b)).isEqualTo("SOLICITADO");
    }

    @Test
    void approvalsOfOtherDatesDoNotBlock() throws Exception {
        Account encargado = staff();
        long id = equipment("Fechas distintas " + unique(), 1);
        approved(student().id(), id, 1, day(10), day(11));
        long b = pendingLoan(student().id(), id, 1, day(3), day(4));

        approve(encargado, b).andExpect(status().isOk());
    }

    @Test
    void aDeliveredLoanRetainsItsUnitsEvenAfterItsEndDate() throws Exception {
        Account encargado = staff();
        long id = equipment("Entregado vencido " + unique(), 1);
        loan(student().id(), id, 1, "ENTREGADO", day(-5), day(-2), day(-5).atTime(10, 0));
        long b = pendingLoan(student().id(), id, 1, day(1), day(2));

        approve(encargado, b).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("INSUFFICIENT_UNITS"));
    }

    @Test
    void severalEquipmentWithOneShortReportsOnlyThatOne() throws Exception {
        Account encargado = staff();
        long rich = equipment("Con unidades " + unique(), 5);
        long poor = equipment("Sin unidades " + unique(), 1);
        approved(student().id(), poor, 1, day(2), day(3));
        long b = pendingLoan(student().id(), rich, 1, day(2), day(3));
        insert("loan_items", Map.of("loan_id", b, "equipment_id", poor, "quantity", 1));

        approve(encargado, b).andExpect(status().isConflict())
                .andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].equipmentId").value(poor));

        assertThat(statusOf(b)).isEqualTo("SOLICITADO");
    }

    // ---------------------------------------------------------------- escenarios 6 y 13: estado

    @Test
    void scenario6ARejectedLoanCannotBeApproved() throws Exception {
        Account encargado = staff();
        long id = equipment("Rechazado " + unique(), 3);
        long loanId = loan(student().id(), id, 1, "RECHAZADO_MANUAL", day(2), day(3), null);

        approve(encargado, loanId).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("LOAN_NOT_PENDING"))
                .andExpect(jsonPath("$.detail").value(PENDING_MESSAGE));

        assertThat(statusOf(loanId)).isEqualTo("RECHAZADO");
    }

    @Test
    void scenario13AnApprovedLoanIsNotRejected() throws Exception {
        Account encargado = staff();
        long id = equipment("Aprobado " + unique(), 3);
        long loanId = approved(student().id(), id, 1, day(2), day(3));

        reject(encargado, loanId, "Equipo ya no disponible").andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("LOAN_NOT_PENDING"))
                .andExpect(jsonPath("$.detail").value(PENDING_MESSAGE));

        assertThat(statusOf(loanId)).isEqualTo("APROBADO");
    }

    @Test
    void approvingAnAlreadyApprovedLoanIsRejected() throws Exception {
        Account encargado = staff();
        long id = equipment("Doble aprobacion " + unique(), 3);
        long loanId = approved(student().id(), id, 1, day(2), day(3));

        approve(encargado, loanId).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("LOAN_NOT_PENDING"));
    }

    // ---------------------------------------------------------------- escenarios 7 y permisos

    @Test
    void scenario7AStudentCannotApproveOrReject() throws Exception {
        Account ana = student();
        long id = equipment("Permisos " + unique(), 3);
        long loanId = pendingLoan(ana.id(), id, 1, day(2), day(3));

        approve(ana, loanId).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ACCESS_DENIED"))
                .andExpect(jsonPath("$.detail").value("Acceso denegado"));
        reject(ana, loanId, "Equipo reservado para examen").andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));

        assertThat(statusOf(loanId)).isEqualTo("SOLICITADO");
    }

    @Test
    void withoutATokenApprovingIsUnauthenticated() throws Exception {
        mvc.perform(post("/api/loans/1/approval")).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
    }

    @Test
    void aMissingLoanIsNotFoundForApproveAndReject() throws Exception {
        Account encargado = staff();

        approve(encargado, 999_999_999L).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("LOAN_NOT_FOUND"));
        reject(encargado, 999_999_999L, "Equipo reservado para examen").andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("LOAN_NOT_FOUND"));
    }

    // ---------------------------------------------------------------- escenario 8: mantenimiento

    @Test
    void scenario8AnEquipmentInMaintenanceBlocksTheApprovalButTheRequestCanBeRejected() throws Exception {
        Account encargado = staff();
        long id = equipment("Mantenimiento " + unique(), 3, "MANTENIMIENTO");
        long loanId = pendingLoan(student().id(), id, 1, day(2), day(3));

        approve(encargado, loanId).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("EQUIPMENT_UNAVAILABLE"))
                .andExpect(jsonPath("$.detail").value("Equipo no disponible"));
        assertThat(statusOf(loanId)).isEqualTo("SOLICITADO");

        reject(encargado, loanId, "Equipo en mantenimiento").andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("RECHAZADO"));
    }

    // ---------------------------------------------------------------- escenarios 9 y 10: fechas

    @Test
    void scenario9ARangeThatAlreadyEndedCannotBeApproved() throws Exception {
        Account encargado = staff();
        long id = equipment("Terminado " + unique(), 3);
        long loanId = pendingLoan(student().id(), id, 1, day(-5), day(-3));

        approve(encargado, loanId).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("LOAN_ALREADY_ENDED"))
                .andExpect(jsonPath("$.detail").value("La solicitud ya terminó"));
        assertThat(statusOf(loanId)).isEqualTo("SOLICITADO");
    }

    @Test
    void scenario10ARangeThatAlreadyStartedCannotBeApproved() throws Exception {
        Account encargado = staff();
        long id = equipment("Iniciado " + unique(), 3);
        long loanId = pendingLoan(student().id(), id, 1, day(-1), day(2));

        approve(encargado, loanId).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("LOAN_ALREADY_STARTED"))
                .andExpect(jsonPath("$.detail").value("La solicitud ya inició"));
        assertThat(statusOf(loanId)).isEqualTo("SOLICITADO");
    }

    // ---------------------------------------------------------------- escenarios 11 y 12: horario

    @Test
    void scenario11ApprovingAtFiveOhOneIsOutsideTheServiceHours() throws Exception {
        at(LocalTime.of(17, 1));
        Account encargado = staff();
        long id = equipment("Fuera de horario " + unique(), 3);
        long loanId = pendingLoan(student().id(), id, 1, day(1), day(2));

        approve(encargado, loanId).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("OUTSIDE_APPROVAL_HOURS"))
                .andExpect(jsonPath("$.detail").value("Las aprobaciones se hacen de 8:00 AM a 5:00 PM"));
        assertThat(statusOf(loanId)).isEqualTo("SOLICITADO");
    }

    @Test
    void approvingBeforeEightAmIsOutsideTheServiceHoursAndAtEightAmIsAllowed() throws Exception {
        at(LocalTime.of(7, 59));
        Account early = staff();
        long id = equipment("Madrugada " + unique(), 3);
        long loanId = pendingLoan(student().id(), id, 1, day(1), day(2));

        approve(early, loanId).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("OUTSIDE_APPROVAL_HOURS"));

        at(LocalTime.of(8, 0));
        Account opening = staff();
        approve(opening, loanId).andExpect(status().isOk());
    }

    @Test
    void aRejectionIsAllowedOutsideTheServiceHours() throws Exception {
        at(LocalTime.of(22, 0));
        Account encargado = staff();
        long id = equipment("Rechazo nocturno " + unique(), 3);
        long loanId = pendingLoan(student().id(), id, 1, day(1), day(2));

        reject(encargado, loanId, "Equipo reservado para examen").andExpect(status().isOk());
    }

    // ---------------------------------------------------------------- escenarios 2 y 3: rechazar

    @Test
    void scenario2RejectingWithAReasonStoresItAndTheStudentSeesIt() throws Exception {
        Account encargado = staff();
        Account ana = student();
        long id = equipment("Rechazar " + unique(), 3);
        long loanId = pendingLoan(ana.id(), id, 1, day(2), day(3));

        reject(encargado, loanId, "  Equipo reservado para examen  ").andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("RECHAZADO"))
                .andExpect(jsonPath("$.closureReason").value("RECHAZO_MANUAL"))
                .andExpect(jsonPath("$.closureNote").value("Equipo reservado para examen"))
                .andExpect(jsonPath("$.closedAt").value("2031-06-10T09:00:00-05:00"))
                .andExpect(jsonPath("$.pickupDeadline").value(nullValue()))
                .andExpect(jsonPath("$.statusHistory", hasSize(1)))
                .andExpect(jsonPath("$.statusHistory[0].toStatus").value("RECHAZADO"))
                .andExpect(jsonPath("$.statusHistory[0].changedBy").value("Cuenta ENCARGADO"));

        Map<String, Object> row = jdbc.queryForMap(
                "SELECT status, closed_by, closure_reason, closure_note, closed_at FROM loans WHERE id = ?", loanId);
        assertThat(row.get("closed_by")).isEqualTo(encargado.id());
        assertThat(row.get("closure_reason")).isEqualTo("RECHAZO_MANUAL");
        assertThat(row.get("closure_note")).isEqualTo("Equipo reservado para examen");
        assertThat(row.get("closed_at")).isEqualTo(NOW);
        // El estudiante ve el motivo en su solicitud y en "Mis préstamos".
        mvc.perform(as(get("/api/loans/" + loanId), ana)).andExpect(jsonPath("$.closureNote")
                .value("Equipo reservado para examen"));
        mvc.perform(as(get("/api/loans/mine"), ana)).andExpect(jsonPath("$.content[0].status").value("RECHAZADO"))
                .andExpect(jsonPath("$.content[0].closureNote").value("Equipo reservado para examen"));
        // RN-05a.5: un rechazado no retiene.
        assertThat(usage.retainedUnits(id, day(2), day(3))).isZero();
        assertThat(events.stream(LoanStatusChangedEvent.class).filter(e -> e.loanId() == loanId).toList())
                .singleElement().satisfies(event -> {
                    assertThat(event.toStatus()).isEqualTo("RECHAZADO");
                    assertThat(event.closureReason()).isEqualTo("RECHAZO_MANUAL");
                    assertThat(event.actorId()).isEqualTo(encargado.id());
                });
    }

    @Test
    void scenario3AShortReasonIsRejectedWithTheExactMessageAndTheLoanStaysPending() throws Exception {
        Account encargado = staff();
        long id = equipment("Motivo corto " + unique(), 3);
        long loanId = pendingLoan(student().id(), id, 1, day(2), day(3));

        reject(encargado, loanId, "No").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors[0].field").value("reason"))
                .andExpect(jsonPath("$.errors[0].message").value("El motivo debe tener entre 10 y 250 caracteres"));

        assertThat(statusOf(loanId)).isEqualTo("SOLICITADO");
        assertThat(historyCount(loanId)).isZero();
    }

    @Test
    void aReasonOfOnlySpacesOrOverTwoHundredFiftyCharactersIsRejected() throws Exception {
        Account encargado = staff();
        long id = equipment("Motivo invalido " + unique(), 3);
        long loanId = pendingLoan(student().id(), id, 1, day(2), day(3));

        reject(encargado, loanId, "              ").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].message").value("El motivo debe tener entre 10 y 250 caracteres"));
        reject(encargado, loanId, "x".repeat(251)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("reason"));
        rejectBody(encargado, loanId, "{}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("reason"));
        rejectBody(encargado, loanId, "no es json").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));

        assertThat(statusOf(loanId)).isEqualTo("SOLICITADO");
    }

    @Test
    void reasonsOfTenAndTwoHundredFiftyCharactersAreAccepted() throws Exception {
        Account encargado = staff();
        long id = equipment("Motivo limite " + unique(), 3);
        long ten = pendingLoan(student().id(), id, 1, day(2), day(3));
        long max = pendingLoan(student().id(), id, 1, day(2), day(3));

        reject(encargado, ten, "x".repeat(10)).andExpect(status().isOk());
        reject(encargado, max, "y".repeat(250)).andExpect(status().isOk());
    }

    @Test
    void aRequestStartingTodayCanStillBeRejected() throws Exception {
        Account encargado = staff();
        long id = equipment("Rechazo hoy " + unique(), 3);
        long loanId = pendingLoan(student().id(), id, 1, day(0), day(1));

        reject(encargado, loanId, "Equipo reservado para examen").andExpect(status().isOk());
    }

    @Test
    void rn05a8AConflictAPendingRequestWhoseStartDayPassedIsNotRejectedByHand() throws Exception {
        // Conflicto abierto: la historia permite rechazar una SOLICITADO con inicio vencido (RN-05a.8), pero A-12 y
        // chk_loans_closure_timing solo admiten el rechazo manual hasta el dia de inicio. Se responde 409 y la deja
        // a la revision de las 00:05 ("Sin resolver a tiempo").
        Account encargado = staff();
        long id = equipment("Rechazo vencido " + unique(), 3);
        long loanId = pendingLoan(student().id(), id, 1, day(-1), day(2));

        reject(encargado, loanId, "Equipo reservado para examen").andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("LOAN_NOT_PENDING"));

        assertThat(statusOf(loanId)).isEqualTo("SOLICITADO");
    }

    @Test
    void aRejectedLoanCannotBeRejectedAgain() throws Exception {
        Account encargado = staff();
        long id = equipment("Doble rechazo " + unique(), 3);
        long loanId = pendingLoan(student().id(), id, 1, day(2), day(3));
        reject(encargado, loanId, "Equipo reservado para examen").andExpect(status().isOk());

        reject(encargado, loanId, "Equipo reservado para examen").andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("LOAN_NOT_PENDING"));
        assertThat(historyCount(loanId)).isEqualTo(1);
    }

    // ---------------------------------------------------------------- bandeja

    @Test
    void theInboxListsPendingRequestsByStartDateWithRequesterAndItems() throws Exception {
        Account encargado = staff();
        Account ana = student();
        String name = "Bandeja " + unique();
        long id = equipment(name, 9);
        long later = pendingLoan(ana.id(), id, 2, day(105), day(106));
        long sooner = pendingLoan(ana.id(), id, 1, day(102), day(103));
        long approvedOne = approved(ana.id(), id, 1, day(103), day(104));

        String content = mvc.perform(as(get("/api/loans").param("size", "50").param("from", day(100).toString())
                .param("to", day(110).toString()), encargado)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        List<Integer> ids = com.jayway.jsonpath.JsonPath.read(content, "$.content[*].id");
        assertThat(ids).contains((int) sooner, (int) later).doesNotContain((int) approvedOne);
        assertThat(ids.indexOf((int) sooner)).isLessThan(ids.indexOf((int) later));
        mvc.perform(as(get("/api/loans").param("size", "50").param("from", day(100).toString())
                .param("to", day(110).toString()), encargado))
                .andExpect(jsonPath("$.content[?(@.id==" + later + ")].status").value("SOLICITADO"))
                .andExpect(jsonPath("$.content[?(@.id==" + later + ")].requester").value("Cuenta ESTUDIANTE"))
                .andExpect(jsonPath("$.content[?(@.id==" + later + ")].items[0].name").value(name))
                .andExpect(jsonPath("$.content[?(@.id==" + later + ")].items[0].quantity").value(2))
                .andExpect(jsonPath("$.content[?(@.id==" + later + ")].pickupDeadline").value(org.hamcrest.Matchers.contains(nullValue())));
    }

    @Test
    void listingsExposePickupDeadlineOfApprovedLoansSoTheClientNeedsNoDetailCall() throws Exception {
        Account encargado = staff();
        Account ana = student();
        long id = equipment("Plazo " + unique(), 9);
        long loanId = pendingLoan(ana.id(), id, 1, day(2), day(4));
        approve(encargado, loanId).andExpect(status().isOk());

        mvc.perform(as(get("/api/loans").param("status", "APROBADO").param("from", day(2).toString())
                .param("to", day(2).toString()).param("size", "50"), encargado)).andExpect(status().isOk())
                .andExpect(jsonPath("$.content[?(@.id==" + loanId + ")].pickupDeadline")
                        .value("2031-06-12T10:00:00-05:00"));
        mvc.perform(as(get("/api/loans/mine"), ana)).andExpect(status().isOk())
                .andExpect(jsonPath("$.content[?(@.id==" + loanId + ")].pickupDeadline")
                        .value("2031-06-12T10:00:00-05:00"));
    }

    @Test
    void theInboxFiltersByStatusAndByStartDateRangeAndPaginates() throws Exception {
        // Fechas propias de esta prueba: la base es compartida entre clases y otras dejan APROBADOS cerca del día 20.
        Account encargado = staff();
        Account ana = student();
        long id = equipment("Filtros " + unique(), 9);
        long a = approved(ana.id(), id, 1, day(200), day(201));
        long b = approved(ana.id(), id, 1, day(202), day(203));
        approved(ana.id(), id, 1, day(210), day(211));

        mvc.perform(as(get("/api/loans").param("status", "APROBADO").param("from", day(200).toString())
                .param("to", day(203).toString()).param("size", "1"), encargado))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(1)))
                .andExpect(jsonPath("$.content[0].id").value(a))
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.totalPages").value(2))
                .andExpect(jsonPath("$.size").value(1));
        mvc.perform(as(get("/api/loans").param("status", "APROBADO").param("from", day(200).toString())
                .param("to", day(203).toString()).param("size", "1").param("page", "1"), encargado))
                .andExpect(jsonPath("$.content[0].id").value(b));
    }

    @Test
    void theInboxSortsByCreationDescendingWhenAsked() throws Exception {
        Account encargado = staff();
        long id = equipment("Orden " + unique(), 9);
        long first = approved(student().id(), id, 1, day(40), day(41));
        long second = approved(student().id(), id, 1, day(40), day(41));

        mvc.perform(as(get("/api/loans").param("status", "APROBADO").param("from", day(40).toString())
                .param("to", day(41).toString()).param("sort", "createdAt,desc"), encargado)).andExpect(status().isOk())
                // misma fecha de creacion en el sembrado: el id ascendente desempata
                .andExpect(jsonPath("$.content[0].id").value(first))
                .andExpect(jsonPath("$.content[1].id").value(second));
    }

    @Test
    void theInboxHidesPendingRequestsWhoseStartDayPassed() throws Exception {
        Account encargado = staff();
        long id = equipment("Bandeja vencida " + unique(), 9);
        pendingLoan(student().id(), id, 1, day(-2), day(1));

        // Dentro de un rango anterior a hoy no aparece ninguna SOLICITADO: ya no pueden aprobarse (A-12).
        mvc.perform(as(get("/api/loans").param("from", day(-30).toString()).param("to", day(-1).toString()), encargado))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(0));
    }

    @Test
    void theInboxIsForEncargadoAndAdminOnly() throws Exception {
        mvc.perform(as(get("/api/loans"), student())).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
        mvc.perform(as(get("/api/loans"), account(Role.ADMIN))).andExpect(status().isOk());
        mvc.perform(get("/api/loans")).andExpect(status().isUnauthorized());
    }

    @Test
    void theInboxRejectsAnUnknownStatusAnInvertedRangeAndAnOrderOutsideTheWhitelist() throws Exception {
        Account encargado = staff();

        mvc.perform(as(get("/api/loans").param("status", "NOPE"), encargado)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        mvc.perform(as(get("/api/loans").param("from", day(5).toString()).param("to", day(1).toString()), encargado))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].field").value("to"));
        mvc.perform(as(get("/api/loans").param("sort", "studentId,asc"), encargado)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("sort"));
    }

    @Test
    void theInboxCapsThePageSizeAtFifty() throws Exception {
        Account encargado = staff();

        mvc.perform(as(get("/api/loans").param("size", "500"), encargado)).andExpect(status().isOk())
                .andExpect(jsonPath("$.size").value(50));
    }

    // ---------------------------------------------------------------- estado tras aprobar

    @Test
    void anApprovedLoanOfTheSessionClockHasAnAdvancedVersionAndNoDuplicatedHistoryRows() throws Exception {
        Account encargado = staff();
        long id = equipment("Version " + unique(), 3);
        long loanId = pendingLoan(student().id(), id, 1, day(2), day(3));

        approve(encargado, loanId).andExpect(status().isOk());
        clock.advance(Duration.ofMinutes(1));
        approve(encargado, loanId).andExpect(status().isConflict());

        assertThat(jdbc.queryForObject("SELECT version FROM loans WHERE id = ?", Long.class, loanId)).isEqualTo(1L);
        assertThat(historyCount(loanId)).isEqualTo(1);
    }

    @Test
    void theFullFlowFromTheStudentRequestToTheApprovalKeepsTheWholeTimeline() throws Exception {
        Account ana = student();
        Account encargado = staff();
        long id = equipment("Flujo completo " + unique(), 2);
        String created = mvc.perform(as(post("/api/loans").contentType(MediaType.APPLICATION_JSON)
                .content(body(day(2), day(3), id, 2)), ana)).andExpect(status().isCreated()).andReturn().getResponse()
                .getContentAsString();
        long loanId = ((Number) com.jayway.jsonpath.JsonPath.read(created, "$.id")).longValue();
        clock.advance(Duration.ofMinutes(5));

        approve(encargado, loanId).andExpect(status().isOk())
                .andExpect(jsonPath("$.statusHistory", hasSize(2)))
                .andExpect(jsonPath("$.statusHistory[0].toStatus").value("SOLICITADO"))
                .andExpect(jsonPath("$.statusHistory[0].changedBy").value("Cuenta ESTUDIANTE"))
                .andExpect(jsonPath("$.statusHistory[1].fromStatus").value("SOLICITADO"))
                .andExpect(jsonPath("$.statusHistory[1].toStatus").value("APROBADO"))
                .andExpect(jsonPath("$.statusHistory[1].changedBy").value("Cuenta ENCARGADO"))
                .andExpect(jsonPath("$.statusHistory[1].changedAt").value("2031-06-10T09:05:00-05:00"))
                .andExpect(jsonPath("$.approvedAt").value("2031-06-10T09:05:00-05:00"));

        // Una nueva solicitud por esas unidades ya no tiene disponibilidad: quedaron retenidas.
        mvc.perform(as(post("/api/loans").contentType(MediaType.APPLICATION_JSON)
                .content(body(day(2), day(3), id, 1)), student())).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INSUFFICIENT_UNITS"));
    }
}
