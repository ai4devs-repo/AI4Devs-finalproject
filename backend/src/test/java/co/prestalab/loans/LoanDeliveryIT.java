package co.prestalab.loans;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import co.prestalab.catalog.api.EquipmentUsageService;
import co.prestalab.loans.api.event.LoanStatusChangedEvent;
import co.prestalab.shared.security.Role;
import co.prestalab.support.MutableClock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

/**
 * PLAB-75 (HU-05b) con MySQL 8 real: los escenarios de la entrega, los permisos, la fecha fin efectiva generada por
 * MySQL, el historial, el evento, el UPDATE condicional y la entrega doble simultanea. Hoy es el 10 de junio de 2031 a
 * las 09:00; cada prueba que mueve el reloj lo hace antes de iniciar sesion y se restablece al terminar.
 */
@RecordApplicationEvents
class LoanDeliveryIT extends AbstractLoanIT {

    private static final String NOT_APPROVED = "Solo se entregan préstamos aprobados";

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

    private ResultActions deliver(Account account, long loanId) throws Exception {
        return mvc.perform(as(post("/api/loans/" + loanId + "/delivery"), account));
    }

    private String statusOf(long loanId) {
        return jdbc.queryForObject("SELECT status FROM loans WHERE id = ?", String.class, loanId);
    }

    private long historyCount(long loanId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM loan_status_history WHERE loan_id = ?", Long.class, loanId);
    }

    private void expectConflict(ResultActions result, String code, String message) throws Exception {
        result.andExpect(status().isConflict()).andExpect(jsonPath("$.code").value(code))
                .andExpect(jsonPath("$.detail").value(message));
    }

    // ---------------------------------------------------------------- camino feliz

    @Test
    void scenario1DeliveringRegistersWhenAndWhoAndKeepsTheUnitsRetained() throws Exception {
        Account encargado = account(Role.ENCARGADO);
        long id = equipment("Trípode entrega " + unique(), 5);
        long loanId = approved(student().id(), id, 2, TODAY, day(2));
        at(LocalTime.of(8, 30));

        deliver(encargado, loanId).andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(loanId))
                .andExpect(jsonPath("$.status").value("ENTREGADO"))
                .andExpect(jsonPath("$.deliveredAt").value("2031-06-10T08:30:00-05:00"))
                // entregada dentro de la fecha fin: la fecha fin efectiva es la fecha fin
                .andExpect(jsonPath("$.effectiveEndDate").value(day(2).toString()))
                .andExpect(jsonPath("$.statusHistory", hasSize(1)))
                .andExpect(jsonPath("$.statusHistory[0].fromStatus").value("APROBADO"))
                .andExpect(jsonPath("$.statusHistory[0].toStatus").value("ENTREGADO"))
                .andExpect(jsonPath("$.statusHistory[0].changedBy").value("Cuenta ENCARGADO"));

        Map<String, Object> row = jdbc.queryForMap("SELECT status, delivered_by, delivered_at, version FROM loans "
                + "WHERE id = ?", loanId);
        assertThat(row.get("status")).isEqualTo("ENTREGADO");
        assertThat(row.get("delivered_by")).isEqualTo(encargado.id());
        assertThat(row.get("delivered_at")).isEqualTo(TODAY.atTime(8, 30));
        assertThat(((Number) row.get("version")).longValue()).isEqualTo(1L);
        assertThat(historyCount(loanId)).isEqualTo(1);
        // Escenario 7: un ENTREGADO sigue reteniendo sus 2 unidades.
        assertThat(usage.retainedUnits(id, TODAY, day(2))).isEqualTo(2);
    }

    @Test
    void deliveringPublishesTheStatusChangedEventWithTheDeliverer() throws Exception {
        Account encargado = account(Role.ENCARGADO);
        Account ana = student();
        long id = equipment("Trípode entrega evento " + unique(), 3);
        long loanId = approved(ana.id(), id, 1, TODAY, day(1));

        deliver(encargado, loanId).andExpect(status().isOk());

        assertThat(events.stream(LoanStatusChangedEvent.class).filter(e -> e.loanId() == loanId).toList())
                .singleElement().satisfies(event -> {
                    assertThat(event.fromStatus()).isEqualTo("APROBADO");
                    assertThat(event.toStatus()).isEqualTo("ENTREGADO");
                    assertThat(event.studentId()).isEqualTo(ana.id());
                    assertThat(event.actorId()).isEqualTo(encargado.id());
                    assertThat(event.changedAt()).isEqualTo(NOW);
                    assertThat(event.closureReason()).isNull();
                });
    }

    @Test
    void anAdminCanDeliver() throws Exception {
        Account admin = account(Role.ADMIN);
        long id = equipment("Trípode entrega admin " + unique(), 3);
        long loanId = approved(student().id(), id, 1, TODAY, day(1));

        deliver(admin, loanId).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("ENTREGADO"));

        assertThat(jdbc.queryForObject("SELECT delivered_by FROM loans WHERE id = ?", Long.class, loanId))
                .isEqualTo(admin.id());
    }

    @Test
    void scenario8At959StillDeliversAndAt1000TheDeadlineHasExpired() throws Exception {
        long id = equipment("Trípode entrega plazo " + unique(), 5);
        Account ana = student();
        long inTime = approved(ana.id(), id, 1, TODAY, day(2));
        long expired = approved(ana.id(), id, 1, TODAY, day(2));
        at(LocalDateTime.of(TODAY, LocalTime.of(9, 59, 59)));
        Account encargado = account(Role.ENCARGADO);

        deliver(encargado, inTime).andExpect(status().isOk());

        // Escenario 5: a las 10:00 AM el plazo de recogida (hasta las 10:00 AM) ya vencio.
        at(LocalTime.of(10, 0));
        expectConflict(deliver(encargado, expired), "LOAN_NOT_APPROVED", NOT_APPROVED);
        assertThat(statusOf(expired)).isEqualTo("APROBADO");
        assertThat(historyCount(expired)).isZero();
    }

    @Test
    void scenario11DeliveringAfterTheEndDateSetsTheEffectiveEndDateToTheDeliveryDay() throws Exception {
        long id = equipment("Trípode entrega tardia " + unique(), 3);
        // Prestamo de 1 dia (ayer) aprobado ayer a las 5:00 PM: plazo hasta las 10:00 AM de hoy.
        long loanId = loan(student().id(), id, 1, "APROBADO", day(-1), day(-1), TODAY.atTime(10, 0));
        jdbc.update("UPDATE loans SET approved_at = ? WHERE id = ?", day(-1).atTime(17, 0), loanId);
        at(LocalTime.of(8, 30));
        Account encargado = account(Role.ENCARGADO);

        deliver(encargado, loanId).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ENTREGADO"))
                .andExpect(jsonPath("$.endDate").value(day(-1).toString()))
                .andExpect(jsonPath("$.effectiveEndDate").value(TODAY.toString()));

        assertThat(jdbc.queryForObject("SELECT effective_end_date FROM loans WHERE id = ?", java.sql.Date.class, loanId)
                .toLocalDate()).isEqualTo(TODAY);
    }

    @Test
    void scenario10DeliversTheNextDayInsideADeadlineThatCrossedMidnight() throws Exception {
        long id = equipment("Trípode entrega madrugada " + unique(), 3);
        // Del 9 al 11, aprobado el 9 a las 4:00 PM (plazo hasta las 9:00 AM del 10, hoy).
        long loanId = loan(student().id(), id, 1, "APROBADO", day(-1), day(1), TODAY.atTime(9, 0));
        jdbc.update("UPDATE loans SET approved_at = ? WHERE id = ?", day(-1).atTime(16, 0), loanId);
        at(LocalTime.of(8, 30));

        deliver(account(Role.ENCARGADO), loanId).andExpect(status().isOk())
                .andExpect(jsonPath("$.effectiveEndDate").value(day(1).toString()));
    }

    // ---------------------------------------------------------------- errores de negocio

    @Test
    void scenario2APendingLoanIsNotDelivered() throws Exception {
        Account encargado = account(Role.ENCARGADO);
        long loanId = loan(student().id(), equipment("Trípode entrega " + unique(), 3), 1, "SOLICITADO", TODAY, day(1), null);

        expectConflict(deliver(encargado, loanId), "LOAN_NOT_APPROVED", NOT_APPROVED);

        assertThat(statusOf(loanId)).isEqualTo("SOLICITADO");
        assertThat(historyCount(loanId)).isZero();
    }

    @Test
    void closedAndAlreadyDeliveredLoansAreNotDelivered() throws Exception {
        Account encargado = account(Role.ENCARGADO);
        Account ana = student();
        long id = equipment("Trípode entrega " + unique(), 5);
        long notPickedUp = loan(ana.id(), id, 1, "NO_RECOGIDO", TODAY, day(2), TODAY.atTime(8, 30));
        long delivered = loan(ana.id(), id, 1, "ENTREGADO", TODAY, day(2), TODAY.atTime(10, 0));
        long returned = loan(ana.id(), id, 1, "DEVUELTO", TODAY, day(2), TODAY.atTime(10, 0));
        long cancelled = loan(ana.id(), id, 1, "CANCELADO", TODAY, day(2), null);

        for (long loanId : new long[] {notPickedUp, delivered, returned, cancelled}) {
            expectConflict(deliver(encargado, loanId), "LOAN_NOT_APPROVED", NOT_APPROVED);
        }
        assertThat(statusOf(notPickedUp)).isEqualTo("RECHAZADO");
        assertThat(statusOf(delivered)).isEqualTo("ENTREGADO");
        assertThat(statusOf(returned)).isEqualTo("DEVUELTO");
        assertThat(statusOf(cancelled)).isEqualTo("CANCELADO");
    }

    @Test
    void scenario3BeforeTheStartDayTheLoanHasNotStarted() throws Exception {
        Account encargado = account(Role.ENCARGADO);
        long id = equipment("Trípode entrega " + unique(), 3);
        long loanId = approved(student().id(), id, 1, day(5), day(7));

        expectConflict(deliver(encargado, loanId), "LOAN_NOT_STARTED", "El préstamo aún no inicia");

        assertThat(statusOf(loanId)).isEqualTo("APROBADO");
    }

    @Test
    void scenario4At759TheServiceHasNotStartedAndAt800ItDelivers() throws Exception {
        long id = equipment("Trípode entrega servicio " + unique(), 5);
        Account ana = student();
        long first = approved(ana.id(), id, 1, TODAY, day(2));
        at(LocalTime.of(7, 59));
        Account encargado = account(Role.ENCARGADO);

        expectConflict(deliver(encargado, first), "SERVICE_NOT_STARTED", "El servicio inicia a las 8:00 AM");
        assertThat(statusOf(first)).isEqualTo("APROBADO");

        at(LocalTime.of(8, 0));
        deliver(encargado, first).andExpect(status().isOk());
    }

    @Test
    void afterClosingTimeInsideTheDeadlineP_E2_4UsesTheServiceMessageProvisionally() throws Exception {
        long id = equipment("Trípode entrega cierre " + unique(), 3);
        // 1 dia de hoy aprobado a las 4:30 PM: plazo hasta las 10:00 AM de manana.
        long loanId = loan(student().id(), id, 1, "APROBADO", TODAY, TODAY, day(1).atTime(10, 0));
        jdbc.update("UPDATE loans SET approved_at = ? WHERE id = ?", TODAY.atTime(16, 30), loanId);
        at(LocalTime.of(17, 1));
        Account encargado = account(Role.ENCARGADO);

        expectConflict(deliver(encargado, loanId), "SERVICE_NOT_STARTED", "El servicio inicia a las 8:00 AM");

        at(LocalTime.of(17, 0));
        deliver(encargado, loanId).andExpect(status().isOk());
    }

    @Test
    void scenario12ATotalThatNoLongerCoversTheQuantityBlocksTheDelivery() throws Exception {
        Account encargado = account(Role.ENCARGADO);
        long id = equipment("Trípode entrega reducida " + unique(), 5);
        long loanId = approved(student().id(), id, 2, TODAY, day(2));
        jdbc.update("UPDATE equipment SET total_units = 1 WHERE id = ?", id);

        deliver(encargado, loanId).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INSUFFICIENT_UNITS"))
                .andExpect(jsonPath("$.detail").value("Unidades insuficientes"))
                .andExpect(jsonPath("$.items[0].equipmentId").value(id))
                .andExpect(jsonPath("$.items[0].requested").value(2))
                .andExpect(jsonPath("$.items[0].available").value(1));

        assertThat(statusOf(loanId)).isEqualTo("APROBADO");
        assertThat(historyCount(loanId)).isZero();
    }

    // ---------------------------------------------------------------- permisos y recursos

    @Test
    void scenario6AStudentCannotDeliverNotEvenTheirOwnLoan() throws Exception {
        Account ana = student();
        long loanId = approved(ana.id(), equipment("Trípode entrega " + unique(), 3), 1, TODAY, day(1));

        deliver(ana, loanId).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ACCESS_DENIED"))
                .andExpect(jsonPath("$.detail").value("Acceso denegado"));

        assertThat(statusOf(loanId)).isEqualTo("APROBADO");
    }

    @Test
    void anonymousAndUnknownLoansAreRejected() throws Exception {
        mvc.perform(post("/api/loans/1/delivery")).andExpect(status().isUnauthorized());

        deliver(account(Role.ENCARGADO), 999_999_999L).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("LOAN_NOT_FOUND"))
                .andExpect(jsonPath("$.closureNote").doesNotExist());
    }

    // ---------------------------------------------------------------- concurrencia

    @Test
    void twoSimultaneousDeliveriesOfTheSameLoanDeliverItExactlyOnce() throws Exception {
        long id = equipment("Trípode entrega doble " + unique(), 5);
        long loanId = approved(student().id(), id, 2, TODAY, day(2));
        Account first = account(Role.ENCARGADO);
        Account second = account(Role.ENCARGADO);

        List<MvcResult> results = race(List.of(
                () -> mvc.perform(as(post("/api/loans/" + loanId + "/delivery"), first)).andReturn(),
                () -> mvc.perform(as(post("/api/loans/" + loanId + "/delivery"), second)).andReturn()));

        List<Integer> statuses = results.stream().map(r -> r.getResponse().getStatus()).sorted().toList();
        assertThat(statuses).containsExactly(200, 409);
        MvcResult loser = results.stream().filter(r -> r.getResponse().getStatus() == 409).findFirst().orElseThrow();
        assertThat(loser.getResponse().getContentAsString()).contains("LOAN_NOT_APPROVED");
        assertThat(statusOf(loanId)).isEqualTo("ENTREGADO");
        assertThat(historyCount(loanId)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT version FROM loans WHERE id = ?", Long.class, loanId)).isEqualTo(1L);
        assertThat(usage.retainedUnits(id, TODAY, day(2))).isEqualTo(2);
    }

    @Test
    void sixSimultaneousDeliveriesOfDifferentLoansOnTheSameEquipmentAllSucceedWithoutDeadlocks() throws Exception {
        long id = equipment("Trípode entrega masiva " + unique(), 20);
        Account encargado = account(Role.ENCARGADO);
        List<Long> loanIds = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            loanIds.add(approved(student().id(), id, 1, TODAY, day(2)));
        }

        List<MvcResult> results = race(loanIds.stream().<Callable<MvcResult>>map(loanId -> () ->
                mvc.perform(as(post("/api/loans/" + loanId + "/delivery"), encargado)).andReturn()).toList());

        assertThat(results).allSatisfy(r -> assertThat(r.getResponse().getStatus()).isEqualTo(200));
        assertThat(loanIds).allSatisfy(loanId -> assertThat(statusOf(loanId)).isEqualTo("ENTREGADO"));
    }

    @Test
    void theResponseOfAnUndeliveredLoanStillHasNoDeliveryMilestones() throws Exception {
        Account encargado = account(Role.ENCARGADO);
        long loanId = approved(student().id(), equipment("Trípode entrega " + unique(), 3), 1, TODAY, day(1));
        mvc.perform(as(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/loans/" + loanId),
                encargado)).andExpect(status().isOk()).andExpect(jsonPath("$.deliveredAt").value(nullValue()))
                .andExpect(jsonPath("$.effectiveEndDate").value(nullValue()));
    }

    private <T> List<T> race(List<? extends Callable<T>> tasks) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(tasks.size());
        try {
            CountDownLatch ready = new CountDownLatch(tasks.size());
            CountDownLatch go = new CountDownLatch(1);
            List<Future<T>> futures = new ArrayList<>();
            for (Callable<T> task : tasks) {
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    go.await();
                    return task.call();
                }));
            }
            assertThat(ready.await(30, TimeUnit.SECONDS)).isTrue();
            go.countDown();
            List<T> results = new ArrayList<>();
            for (Future<T> future : futures) {
                results.add(future.get(60, TimeUnit.SECONDS));
            }
            return results;
        } finally {
            pool.shutdownNow();
        }
    }
}
