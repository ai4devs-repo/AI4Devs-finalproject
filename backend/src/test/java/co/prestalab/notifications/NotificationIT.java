package co.prestalab.notifications;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import co.prestalab.loans.AbstractLoanIT;
import co.prestalab.loans.api.event.LoanStatusChangedEvent;
import co.prestalab.shared.security.Role;
import java.util.List;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * PLAB-16 (H-Alertas) con MySQL 8 real: destinatarios de NO_RECOGIDO y SIN_RESOLVER_A_TIEMPO, idempotencia, reversion
 * de la transicion si la alerta falla, lectura propia y ajena, y numero constante de consultas de la bandeja. El evento
 * se publica dentro de una transaccion, como lo hace la transicion de {@code loans}.
 */
class NotificationIT extends AbstractLoanIT {

    @Autowired
    private ApplicationEventPublisher publisher;
    @Autowired
    private TransactionTemplate tx;
    @Autowired
    private jakarta.persistence.EntityManagerFactory entityManagerFactory;

    private void publish(long loanId, long studentId, String reason) {
        tx.executeWithoutResult(status -> publisher.publishEvent(new LoanStatusChangedEvent(loanId, studentId,
                "APROBADO", "RECHAZADO", reason, null, NOW, null)));
    }

    private List<Long> recipientsOf(long loanId) {
        return jdbc.queryForList("SELECT recipient_id FROM notifications WHERE loan_id = ? ORDER BY recipient_id",
                Long.class, loanId);
    }

    private long notPickedUpLoan(Account holder) {
        return loan(holder.id(), equipment("Cámara " + unique(), 3), 1, "NO_RECOGIDO", day(-1), day(-1),
                day(-1).atTime(10, 0));
    }

    @Test
    void notPickedUpAlertsTheHolderAndEveryActiveStaffButNoAdminNorDeactivatedAccounts() throws Exception {
        Account holder = student();
        Account staff = account(Role.ENCARGADO);
        Account admin = account(Role.ADMIN);
        Account gone = account(Role.ENCARGADO);
        jdbc.update("UPDATE users SET deleted_at = ? WHERE id = ?", NOW.minusDays(1), gone.id());
        long loanId = notPickedUpLoan(holder);

        publish(loanId, holder.id(), "NO_RECOGIDO");

        List<Long> recipients = recipientsOf(loanId);
        assertThat(recipients).contains(holder.id(), staff.id()).doesNotContain(admin.id(), gone.id());
        List<Long> activeStaff = jdbc.queryForList(
                "SELECT id FROM users WHERE role = 'ENCARGADO' AND deleted_at IS NULL", Long.class);
        assertThat(recipients).containsExactlyInAnyOrderElementsOf(
                java.util.stream.Stream.concat(activeStaff.stream(), java.util.stream.Stream.of(holder.id()))
                        .distinct().toList());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM notifications WHERE loan_id = ? AND created_at = ?",
                Long.class, loanId, NOW)).isEqualTo(recipients.size());
    }

    @Test
    void unresolvedAlertsOnlyTheHolderAndOtherReasonsCreateNothing() throws Exception {
        Account holder = student();
        account(Role.ENCARGADO);
        long loanId = notPickedUpLoan(holder);

        publish(loanId, holder.id(), "RECHAZO_MANUAL");
        assertThat(recipientsOf(loanId)).isEmpty();

        publish(loanId, holder.id(), "SIN_RESOLVER_A_TIEMPO");
        assertThat(recipientsOf(loanId)).containsExactly(holder.id());
        assertThat(jdbc.queryForObject("SELECT notification_type FROM notifications WHERE loan_id = ?", String.class,
                loanId)).isEqualTo("SIN_RESOLVER_A_TIEMPO");
    }

    @Test
    void repeatingTheEventDoesNotDuplicate() throws Exception {
        Account holder = student();
        account(Role.ENCARGADO);
        long loanId = notPickedUpLoan(holder);

        publish(loanId, holder.id(), "NO_RECOGIDO");
        int first = recipientsOf(loanId).size();
        publish(loanId, holder.id(), "NO_RECOGIDO");

        assertThat(recipientsOf(loanId)).hasSize(first);
    }

    @Test
    void ifTheAlertFailsTheTransitionIsRolledBack() throws Exception {
        Account holder = student();
        String marker = "rollback-" + unique();

        assertThatThrownBy(() -> tx.executeWithoutResult(status -> {
            jdbc.update("UPDATE users SET full_name = ? WHERE id = ?", marker, holder.id());
            // Prestamo inexistente: la llave foranea hace fallar la alerta dentro de la misma transaccion.
            publisher.publishEvent(new LoanStatusChangedEvent(987_654_321L, holder.id(), "APROBADO", "RECHAZADO",
                    "NO_RECOGIDO", null, NOW, null));
        })).isInstanceOf(RuntimeException.class);

        assertThat(jdbc.queryForObject("SELECT full_name FROM users WHERE id = ?", String.class, holder.id()))
                .isNotEqualTo(marker);
    }

    @Test
    void readingIsOwnOnlyAndIdempotent() throws Exception {
        Account holder = student();
        Account other = student();
        long loanId = notPickedUpLoan(holder);
        publish(loanId, holder.id(), "SIN_RESOLVER_A_TIEMPO");
        long id = jdbc.queryForObject("SELECT id FROM notifications WHERE loan_id = ?", Long.class, loanId);

        mvc.perform(as(post("/api/notifications/{id}/read", id), other)).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code", is("NOTIFICATION_NOT_FOUND")));
        mvc.perform(as(post("/api/notifications/{id}/read", 987_654_321L), holder)).andExpect(status().isNotFound());
        assertThat(jdbc.queryForObject("SELECT read_at FROM notifications WHERE id = ?", Object.class, id)).isNull();

        mvc.perform(as(post("/api/notifications/{id}/read", id), holder)).andExpect(status().isNoContent());
        Object firstRead = jdbc.queryForObject("SELECT read_at FROM notifications WHERE id = ?", Object.class, id);
        assertThat(firstRead).isNotNull();
        mvc.perform(as(post("/api/notifications/{id}/read", id), holder)).andExpect(status().isNoContent());
        assertThat(jdbc.queryForObject("SELECT read_at FROM notifications WHERE id = ?", Object.class, id))
                .isEqualTo(firstRead);
    }

    @Test
    void anonymousRequestsAreUnauthorizedAndEveryRoleCanList() throws Exception {
        mvc.perform(get("/api/notifications")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/notifications/unread-count")).andExpect(status().isUnauthorized());
        for (Role role : Role.values()) {
            Account account = account(role);
            mvc.perform(as(get("/api/notifications"), account)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.content", hasSize(0)));
            mvc.perform(as(get("/api/notifications/unread-count"), account)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.count", is(0)));
        }
    }

    @Test
    void theInboxShowsOnlyMineNewestFirstWithLoanDataAndTheCounterDropsOnRead() throws Exception {
        Account holder = student();
        Account other = student();
        long equipmentId = equipment("Proyector Epson", 2);
        long first = loan(holder.id(), equipmentId, 2, "NO_RECOGIDO", day(-2), day(-1), day(-2).atTime(10, 0));
        long second = loan(holder.id(), equipmentId, 1, "NO_RECOGIDO", day(-1), day(-1), day(-1).atTime(10, 0));
        long foreign = loan(other.id(), equipmentId, 1, "NO_RECOGIDO", day(-1), day(-1), day(-1).atTime(10, 0));
        publish(first, holder.id(), "SIN_RESOLVER_A_TIEMPO");
        publish(foreign, other.id(), "SIN_RESOLVER_A_TIEMPO");
        jdbc.update("UPDATE notifications SET created_at = ? WHERE loan_id = ?", NOW.minusHours(2), first);
        publish(second, holder.id(), "SIN_RESOLVER_A_TIEMPO");

        mvc.perform(as(get("/api/notifications/unread-count"), holder)).andExpect(jsonPath("$.count", is(2)));
        mvc.perform(as(get("/api/notifications"), holder)).andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements", is(2)))
                .andExpect(jsonPath("$.content[0].loanId", is((int) second)))
                .andExpect(jsonPath("$.content[1].loanId", is((int) first)))
                .andExpect(jsonPath("$.content[1].type", is("SIN_RESOLVER_A_TIEMPO")))
                .andExpect(jsonPath("$.content[1].requester", is("Cuenta ESTUDIANTE")))
                .andExpect(jsonPath("$.content[1].items[0].name", is("Proyector Epson")))
                .andExpect(jsonPath("$.content[1].items[0].quantity", is(2)))
                .andExpect(jsonPath("$.content[1].startDate", is(day(-2).toString())))
                .andExpect(jsonPath("$.content[1].endDate", is(day(-1).toString())))
                .andExpect(jsonPath("$.content[1].reason", is("No recogido")))
                .andExpect(jsonPath("$.content[1].readAt", nullValue()))
                .andExpect(jsonPath("$.content[1].createdAt").exists());

        long firstId = jdbc.queryForObject("SELECT id FROM notifications WHERE loan_id = ?", Long.class, first);
        mvc.perform(as(post("/api/notifications/{id}/read", firstId), holder)).andExpect(status().isNoContent());

        mvc.perform(as(get("/api/notifications/unread-count"), holder)).andExpect(jsonPath("$.count", is(1)));
        mvc.perform(as(get("/api/notifications").param("unreadOnly", "true"), holder))
                .andExpect(jsonPath("$.content", hasSize(1)))
                .andExpect(jsonPath("$.content[0].loanId", is((int) second)));
        mvc.perform(as(get("/api/notifications").param("size", "1").param("page", "1"), holder))
                .andExpect(jsonPath("$.content", hasSize(1))).andExpect(jsonPath("$.totalPages", is(2)))
                .andExpect(jsonPath("$.content[0].readAt").exists());
        mvc.perform(as(get("/api/notifications").param("size", "500"), holder))
                .andExpect(jsonPath("$.size", is(50)));
    }

    @Test
    void closedAlertsLeaveTheInbox() throws Exception {
        Account holder = student();
        long loanId = notPickedUpLoan(holder);
        publish(loanId, holder.id(), "SIN_RESOLVER_A_TIEMPO");
        jdbc.update("UPDATE notifications SET closed_at = ? WHERE loan_id = ?", NOW, loanId);

        mvc.perform(as(get("/api/notifications"), holder)).andExpect(jsonPath("$.content", hasSize(0)));
        mvc.perform(as(get("/api/notifications/unread-count"), holder)).andExpect(jsonPath("$.count", is(0)));
    }

    @Test
    void listingRunsTheSameNumberOfStatementsForOneOrManyAlerts() throws Exception {
        Statistics statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        statistics.setStatisticsEnabled(true);
        try {
            Account small = student();
            Account large = student();
            long equipmentId = equipment("Micrófono", 5);
            publishFor(small, equipmentId, 1);
            publishFor(large, equipmentId, 6);

            long one = statementsOfListing(small);
            long many = statementsOfListing(large);

            assertThat(many).isEqualTo(one);
        } finally {
            statistics.setStatisticsEnabled(false);
        }
    }

    private void publishFor(Account holder, long equipmentId, int loans) {
        for (int i = 0; i < loans; i++) {
            long id = loan(holder.id(), equipmentId, 1, "NO_RECOGIDO", day(-3 - i), day(-3 - i),
                    day(-3 - i).atTime(10, 0));
            publish(id, holder.id(), "SIN_RESOLVER_A_TIEMPO");
        }
    }

    private long statementsOfListing(Account account) throws Exception {
        Statistics statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        mvc.perform(as(get("/api/notifications"), account)).andExpect(status().isOk());
        statistics.clear();
        mvc.perform(as(get("/api/notifications"), account)).andExpect(status().isOk());
        return statistics.getPrepareStatementCount();
    }
}
