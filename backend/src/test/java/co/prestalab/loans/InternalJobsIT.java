package co.prestalab.loans;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import co.prestalab.loans.api.event.LoanStatusChangedEvent;
import co.prestalab.shared.job.InternalJob;
import co.prestalab.shared.security.Role;
import co.prestalab.support.MutableClock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * PLAB-19 (rechazo automatico y base de tareas) y PLAB-24 (cierre de no recogidos) con MySQL 8 real: el secreto del
 * cron, la revision diaria, el cierre por plazo (limite inclusivo), la idempotencia, la concurrencia y el fallo
 * aislado de una tarea. La base es compartida: solo se comprueban los datos propios de cada prueba. Hoy es el 10 de
 * junio de 2031 a las 09:00; el reloj se restablece al terminar.
 */
@RecordApplicationEvents
class InternalJobsIT extends AbstractLoanIT {

    @TestConfiguration
    static class FailingJobConfig {
        @Bean
        InternalJob failingJob() {
            return new InternalJob() {
                @Override
                public String name() {
                    return "failing-job";
                }

                @Override
                public void run(java.time.Instant now) {
                    throw new IllegalStateException("fallo simulado");
                }
            };
        }
    }

    @Autowired
    private MutableClock clock;
    @Autowired
    private ApplicationEvents events;

    @AfterEach
    void restoreClock() {
        clock.set(NOW.atZone(BOGOTA).toInstant());
    }

    private void at(LocalDateTime local) {
        clock.set(local.atZone(BOGOTA).toInstant());
    }

    private ResultActions call(String path) throws Exception {
        return mvc.perform(withSecret(get(path)));
    }

    private static MockHttpServletRequestBuilder withSecret(MockHttpServletRequestBuilder request) {
        return request.header("Authorization", "Bearer " + CRON_SECRET);
    }

    private Map<String, Object> row(long loanId) {
        return jdbc.queryForMap("SELECT status, closure_reason, closed_by, closed_at FROM loans WHERE id = ?", loanId);
    }

    private long historyRows(long loanId, String toStatus) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM loan_status_history WHERE loan_id = ? AND to_status = ?",
                Long.class, loanId, toStatus);
    }

    private long closureEvents(long loanId) {
        return events.stream(LoanStatusChangedEvent.class)
                .filter(e -> e.loanId() == loanId && e.actorId() == null && e.toStatus().equals("RECHAZADO")).count();
    }

    // ---------- Secreto ----------

    @Test
    void withoutSecretOrWithAWrongOneIs401WithTheGenericMessageAndNoChallenge() throws Exception {
        for (String path : List.of("/api/internal/jobs/daily", "/api/internal/jobs/pickup-expiration",
                "/api/internal/jobs/desconocida")) {
            mvc.perform(get(path)).andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code").value("INVALID_CRON_SECRET"))
                    .andExpect(jsonPath("$.detail").value("No autorizado"))
                    .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.header()
                            .doesNotExist("WWW-Authenticate"));
            mvc.perform(get(path).header("Authorization", "Bearer " + CRON_SECRET + "x"))
                    .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("INVALID_CRON_SECRET"));
        }
    }

    @Test
    void anAccessTokenOfAnyRoleDoesNotWorkOnInternalJobs() throws Exception {
        Account admin = account(Role.ADMIN);
        Account staff = account(Role.ENCARGADO);

        for (Account account : List.of(admin, staff)) {
            mvc.perform(as(get("/api/internal/jobs/daily"), account)).andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code").value("INVALID_CRON_SECRET"));
        }
    }

    @Test
    void encodedPathWithoutSecretIsDenied() throws Exception {
        mvc.perform(get(java.net.URI.create("/api/%69nternal/jobs/daily"))).andExpect(status().isUnauthorized());
    }

    @Test
    void unknownJobIs404OnlyWithAValidSecret() throws Exception {
        call("/api/internal/jobs/desconocida").andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }

    @Test
    void aFailingJobMakesTheEndpointRespond500WithoutDetails() throws Exception {
        call("/api/internal/jobs/failing-job").andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"));
    }

    @Test
    void theSecretIsNotAcceptedInTheQueryString() throws Exception {
        mvc.perform(get("/api/internal/jobs/daily").param("secret", CRON_SECRET))
                .andExpect(status().isUnauthorized());
    }

    // ---------- PLAB-19: Sin resolver a tiempo ----------

    @Test
    void dailyReviewRejectsARequestWhoseStartDayPassedAndLeavesTodaysAlone() throws Exception {
        long student = student().id();
        long equipment = equipment("Proyector " + unique(), 3);
        long yesterday = loan(student, equipment, 1, "SOLICITADO", day(-1), day(0), null);
        long today = loan(student, equipment, 1, "SOLICITADO", day(0), day(0), null);
        long tomorrow = loan(student, equipment, 1, "SOLICITADO", day(1), day(1), null);
        at(TODAY.plusDays(1).atTime(0, 5));

        call("/api/internal/jobs/daily").andExpect(status().isNoContent());

        Map<String, Object> closed = row(yesterday);
        assertThat(closed.get("status")).isEqualTo("RECHAZADO");
        assertThat(closed.get("closure_reason")).isEqualTo("SIN_RESOLVER_A_TIEMPO");
        assertThat(closed.get("closed_by")).isNull();
        assertThat(((LocalDateTime) closed.get("closed_at"))).isEqualTo(TODAY.plusDays(1).atTime(0, 5));
        assertThat(jdbc.queryForObject("SELECT changed_by FROM loan_status_history WHERE loan_id = ? "
                + "AND to_status = 'RECHAZADO'", Long.class, yesterday)).isNull();
        assertThat(closureEvents(yesterday)).isEqualTo(1);
        // Un SOLICITADO que inicia hoy aun puede resolverse; el de manana tambien.
        assertThat(row(tomorrow).get("status")).isEqualTo("SOLICITADO");
        assertThat(row(today).get("status")).isEqualTo("RECHAZADO");
    }

    @Test
    void startingTodayIsNotClosedDuringTheDay() throws Exception {
        long student = student().id();
        long loan = loan(student, equipment("Cámara " + unique(), 2), 1, "SOLICITADO", day(0), day(0), null);
        at(TODAY.atTime(23, 59, 59));

        call("/api/internal/jobs/daily").andExpect(status().isNoContent());

        assertThat(row(loan).get("status")).isEqualTo("SOLICITADO");
        assertThat(historyRows(loan, "RECHAZADO")).isZero();
    }

    @Test
    void runningTheDailyReviewTwiceLeavesASingleHistoryRowAndEvent() throws Exception {
        long loan = loan(student().id(), equipment("Micrófono " + unique(), 2), 1, "SOLICITADO", day(-2), day(-1),
                null);

        call("/api/internal/jobs/daily").andExpect(status().isNoContent());
        call("/api/internal/jobs/daily").andExpect(status().isNoContent());
        call("/api/internal/jobs/daily-review").andExpect(status().isNoContent());

        assertThat(historyRows(loan, "RECHAZADO")).isEqualTo(1);
        assertThat(closureEvents(loan)).isEqualTo(1);
    }

    @Test
    void twoSimultaneousRunsLeaveASingleHistoryRow() throws Exception {
        long equipment = equipment("Parlante " + unique(), 5);
        long student = student().id();
        List<Long> loans = List.of(loan(student, equipment, 1, "SOLICITADO", day(-1), day(-1), null),
                loan(student, equipment, 1, "SOLICITADO", day(-3), day(-2), null));
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Callable<Integer> run = () -> mvc.perform(withSecret(get("/api/internal/jobs/daily"))).andReturn()
                    .getResponse().getStatus();
            List<Future<Integer>> results = pool.invokeAll(List.of(run, run));
            for (Future<Integer> result : results) {
                assertThat(result.get()).isEqualTo(204);
            }
        } finally {
            pool.shutdown();
        }

        for (long loan : loans) {
            assertThat(row(loan).get("status")).isEqualTo("RECHAZADO");
            assertThat(historyRows(loan, "RECHAZADO")).isEqualTo(1);
        }
    }

    @Test
    void closingARequestFreesTheStudentsQuota() throws Exception {
        long student = student().id();
        long equipment = equipment("Tablet " + unique(), 4);
        long stale = loan(student, equipment, 1, "SOLICITADO", day(-1), day(-1), null);
        assertThat(inProgressCount(student)).isEqualTo(1);

        call("/api/internal/jobs/daily").andExpect(status().isNoContent());

        assertThat(row(stale).get("status")).isEqualTo("RECHAZADO");
        assertThat(inProgressCount(student)).isZero();
    }

    // ---------- PLAB-24: No recogido ----------

    @Test
    void pickupExpirationClosesExactlyAtTheDeadlineAndNotASecondBefore() throws Exception {
        long student = student().id();
        long equipment = equipment("Laptop " + unique(), 3);
        long loan = loan(student, equipment, 1, "APROBADO", TODAY, TODAY, TODAY.atTime(10, 0));

        at(TODAY.atTime(9, 59, 59));
        call("/api/internal/jobs/pickup-expiration").andExpect(status().isNoContent());
        assertThat(row(loan).get("status")).isEqualTo("APROBADO");

        at(TODAY.atTime(10, 0, 0));
        call("/api/internal/jobs/pickup-expiration").andExpect(status().isNoContent());

        Map<String, Object> closed = row(loan);
        assertThat(closed.get("status")).isEqualTo("RECHAZADO");
        assertThat(closed.get("closure_reason")).isEqualTo("NO_RECOGIDO");
        assertThat(closed.get("closed_by")).isNull();
        assertThat(closed.get("closed_at")).isEqualTo(TODAY.atTime(10, 0));
        assertThat(jdbc.queryForObject("SELECT changed_by FROM loan_status_history WHERE loan_id = ? "
                + "AND to_status = 'RECHAZADO'", Long.class, loan)).isNull();
        assertThat(closureEvents(loan)).isEqualTo(1);
        assertThat(inProgressCount(student)).isZero();
    }

    @Test
    void pickupExpirationIsIdempotent() throws Exception {
        long loan = loan(student().id(), equipment("Router " + unique(), 3), 1, "APROBADO", day(-1), day(-1),
                day(-1).atTime(10, 0));

        call("/api/internal/jobs/pickup-expiration").andExpect(status().isNoContent());
        call("/api/internal/jobs/pickup-expiration").andExpect(status().isNoContent());

        assertThat(historyRows(loan, "RECHAZADO")).isEqualTo(1);
        assertThat(closureEvents(loan)).isEqualTo(1);
    }

    @Test
    void aDeliveredLoanIsNotClosedByPickupExpiration() throws Exception {
        long loan = loan(student().id(), equipment("Pizarra " + unique(), 3), 1, "ENTREGADO", day(-1), day(0),
                day(-1).atTime(10, 0));
        at(TODAY.atTime(15, 0));

        call("/api/internal/jobs/pickup-expiration").andExpect(status().isNoContent());

        assertThat(row(loan).get("status")).isEqualTo("ENTREGADO");
    }

    @Test
    void theDailyReviewDoesNotCloseAnApprovedLoanStillInItsPickupWindow() throws Exception {
        // Escenario 5e: aprobado el dia anterior, plazo a las 10:00 de hoy; la revision de las 00:05 no lo toca.
        long loan = loan(student().id(), equipment("Telón " + unique(), 3), 1, "APROBADO", day(0), day(0),
                TODAY.atTime(10, 0));
        at(TODAY.atTime(0, 5));

        call("/api/internal/jobs/daily").andExpect(status().isNoContent());

        assertThat(row(loan).get("status")).isEqualTo("APROBADO");
    }

    @Test
    void anApprovedLoanSpanningSeveralDaysIsClosedOnceItsPickupDeadlinePasses() throws Exception {
        LocalDate start = day(-3);
        long loan = loan(student().id(), equipment("Extensión " + unique(), 3), 1, "APROBADO", start, day(2),
                start.atTime(10, 0));

        call("/api/internal/jobs/pickup-expiration").andExpect(status().isNoContent());

        assertThat(row(loan).get("closure_reason")).isEqualTo("NO_RECOGIDO");
    }
}
