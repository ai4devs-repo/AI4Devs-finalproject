package co.prestalab.catalog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import co.prestalab.loans.AbstractLoanIT;
import co.prestalab.shared.security.Role;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.ResultActions;

/** HU-02b (PLAB-23) con MySQL 8 real. Hoy es el 10 de junio de 2031, 09:00 en Bogota. */
class EquipmentRetirementIT extends AbstractLoanIT {

    private ResultActions retire(Account account, long equipmentId) throws Exception {
        return mvc.perform(as(delete("/api/equipment/" + equipmentId), account));
    }

    private Map<String, Object> loanRow(long id) {
        return jdbc.queryForMap("SELECT status, closure_reason, closed_by FROM loans WHERE id = ?", id);
    }

    @Test
    void retiresWithoutLoansAndKeepsReturnedHistory() throws Exception {
        Account staff = account(Role.ENCARGADO);
        long student = student().id();
        long item = equipment("Baja limpia " + unique(), 2);
        long returned = loan(student, item, 1, "DEVUELTO", day(-3), day(-2), day(-3).atTime(10, 0));

        retire(staff, item).andExpect(status().isOk()).andExpect(jsonPath("$.id").value(item))
                .andExpect(jsonPath("$.rejectedLoanIds", hasSize(0)));

        assertThat(jdbc.queryForObject("SELECT deleted_at IS NOT NULL FROM equipment WHERE id = ?", Boolean.class,
                item)).isTrue();
        assertThat(loanRow(returned).get("status")).isEqualTo("DEVUELTO");
        mvc.perform(as(get("/api/equipment/" + item), staff)).andExpect(status().isNotFound());
        retire(staff, item).andExpect(status().isNotFound());
    }

    @Test
    void rejectsPendingRequestsCompletelyWithHistory() throws Exception {
        Account admin = account(Role.ADMIN);
        long student = student().id();
        long retired = equipment("Baja con solicitud " + unique(), 2);
        long other = equipment("Otro equipo " + unique(), 2);
        long pending = loan(student, retired, 1, "SOLICITADO", day(3), day(4), null);
        insert("loan_items", Map.of("loan_id", pending, "equipment_id", other, "quantity", 1));
        long pastStart = loan(student().id(), retired, 1, "SOLICITADO", day(-1), day(1), null);

        retire(admin, retired).andExpect(status().isOk()).andExpect(jsonPath("$.rejectedLoanIds", hasSize(1)))
                .andExpect(jsonPath("$.rejectedLoanIds[0]").value(pending));

        Map<String, Object> row = loanRow(pending);
        assertThat(row.get("status")).isEqualTo("RECHAZADO");
        assertThat(row.get("closure_reason")).isEqualTo("EQUIPO_DADO_DE_BAJA");
        assertThat(((Number) row.get("closed_by")).longValue()).isEqualTo(admin.id());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM loan_status_history WHERE loan_id = ? AND to_status = "
                + "'RECHAZADO'", Integer.class, pending)).isEqualTo(1);
        Map<String, Object> past = loanRow(pastStart);
        assertThat(past.get("closure_reason")).isEqualTo("SIN_RESOLVER_A_TIEMPO");
        assertThat(past.get("closed_by")).isNull();
    }

    @Test
    void activeLoansBlockTheRetirement() throws Exception {
        Account staff = account(Role.ENCARGADO);
        long student = student().id();
        for (String state : List.of("ENTREGADO", "VENCIDO")) {
            long item = equipment("Activo " + state + unique(), 2);
            loan(student().id(), item, 1, state, day(-2), state.equals("VENCIDO") ? day(-1) : day(1), day(-2).atTime(10, 0));
            retire(staff, item).andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("EQUIPMENT_HAS_ACTIVE_LOANS"));
        }
        long approvedItem = equipment("Aprobado vigente " + unique(), 2);
        long approved = loan(student, approvedItem, 1, "APROBADO", day(0), day(1), TODAY.atTime(10, 0));
        retire(staff, approvedItem).andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("El equipo tiene préstamos activos"));
        assertThat(loanRow(approved).get("status")).isEqualTo("APROBADO");
        assertThat(jdbc.queryForObject("SELECT deleted_at IS NULL FROM equipment WHERE id = ?", Boolean.class,
                approvedItem)).isTrue();
    }

    @Test
    void approvedWithExpiredPickupDeadlineDoesNotBlock() throws Exception {
        Account staff = account(Role.ENCARGADO);
        long item = equipment("Aprobado vencido " + unique(), 2);
        loan(student().id(), item, 1, "APROBADO", day(0), day(0), TODAY.atTime(8, 30));

        retire(staff, item).andExpect(status().isOk());
    }

    @Test
    void studentCannotRetire() throws Exception {
        long item = equipment("Sin permiso " + unique(), 2);

        retire(student(), item).andExpect(status().isForbidden());
        assertThat(jdbc.queryForObject("SELECT deleted_at IS NULL FROM equipment WHERE id = ?", Boolean.class, item))
                .isTrue();
    }
}
