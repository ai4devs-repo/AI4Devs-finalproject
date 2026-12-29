package co.prestalab.loans;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import co.prestalab.catalog.api.EquipmentUsageService;
import co.prestalab.loans.api.event.LoanStatusChangedEvent;
import co.prestalab.shared.security.Role;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

/**
 * PLAB-79 (HU-05c) con MySQL 8 real: escenarios de la devolucion, permisos, errores, lectura en el detalle, historial,
 * evento, liberacion de la retencion y la devolucion doble simultanea. Hoy es el 10 de junio de 2031 a las 09:00.
 */
@RecordApplicationEvents
class LoanReturnIT extends AbstractLoanIT {

    private static final String NOT_DELIVERED = "El préstamo no ha sido entregado";
    private static final String MISMATCH = "Las unidades indicadas no coinciden con las prestadas";

    @Autowired
    private EquipmentUsageService usage;
    @Autowired
    private ApplicationEvents events;

    private long delivered(long studentId, long equipmentId, int quantity, LocalDate start, LocalDate end) {
        return loan(studentId, equipmentId, quantity, "ENTREGADO", start, end, start.atTime(10, 0));
    }

    private ResultActions giveBack(Account account, long loanId, String json) throws Exception {
        return mvc.perform(as(post("/api/loans/" + loanId + "/return"), account)
                .contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private static String line(String condition, int quantity, String notes) {
        return "{\"condition\":\"" + condition + "\",\"quantity\":" + quantity
                + (notes == null ? "" : ",\"notes\":\"" + notes + "\"") + "}";
    }

    private static String item(long equipmentId, String... lines) {
        return "{\"equipmentId\":" + equipmentId + ",\"lines\":[" + String.join(",", lines) + "]}";
    }

    private static String items(String... items) {
        return "{\"items\":[" + String.join(",", items) + "]}";
    }

    private String statusOf(long loanId) {
        return jdbc.queryForObject("SELECT status FROM loans WHERE id = ?", String.class, loanId);
    }

    private long historyCount(long loanId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM loan_status_history WHERE loan_id = ?", Long.class, loanId);
    }

    private long returnRows(long loanId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM loan_item_returns r JOIN loan_items i ON i.id = "
                + "r.loan_item_id WHERE i.loan_id = ?", Long.class, loanId);
    }

    // ---------------------------------------------------------------- camino feliz

    @Test
    void scenario1AGoodReturnClosesTheLoanRecordingWhoAndWhenAndReleasesTheUnits() throws Exception {
        Account encargado = account(Role.ENCARGADO);
        long id = equipment("Trípode devolución " + unique(), 5);
        long loanId = delivered(student().id(), id, 2, TODAY, day(2));
        assertThat(usage.retainedUnits(id, TODAY, day(2))).isEqualTo(2);

        giveBack(encargado, loanId, items(item(id, line("BUENO", 2, null)))).andExpect(status().isOk())
                .andExpect(jsonPath("$.loan.id").value(loanId))
                .andExpect(jsonPath("$.loan.status").value("DEVUELTO"))
                .andExpect(jsonPath("$.loan.returnedAt").value("2031-06-10T09:00:00-05:00"))
                .andExpect(jsonPath("$.loan.items[0].returns", hasSize(1)))
                .andExpect(jsonPath("$.loan.items[0].returns[0].condition").value("BUENO"))
                .andExpect(jsonPath("$.loan.items[0].returns[0].quantity").value(2))
                .andExpect(jsonPath("$.loan.items[0].returns[0].notes").doesNotExist())
                .andExpect(jsonPath("$.loan.statusHistory", hasSize(1)))
                .andExpect(jsonPath("$.loan.statusHistory[0].fromStatus").value("ENTREGADO"))
                .andExpect(jsonPath("$.loan.statusHistory[0].toStatus").value("DEVUELTO"))
                .andExpect(jsonPath("$.loan.statusHistory[0].changedBy").value("Cuenta ENCARGADO"))
                .andExpect(jsonPath("$.affectedApprovedLoans", hasSize(0)));

        Map<String, Object> row = jdbc.queryForMap("SELECT status, returned_by, returned_at, version FROM loans "
                + "WHERE id = ?", loanId);
        assertThat(row.get("status")).isEqualTo("DEVUELTO");
        assertThat(row.get("returned_by")).isEqualTo(encargado.id());
        assertThat(row.get("returned_at")).isEqualTo(NOW);
        assertThat(((Number) row.get("version")).longValue()).isEqualTo(1L);
        assertThat(historyCount(loanId)).isEqualTo(1);
        assertThat(returnRows(loanId)).isEqualTo(1);
        // RN-05c.4: las 5 unidades quedan disponibles de inmediato.
        assertThat(usage.retainedUnits(id, TODAY, day(2))).isZero();
    }

    @Test
    void scenario2DefectiveUnitsWithNotesAreStoredPerConditionAndShownInTheDetail() throws Exception {
        Account encargado = account(Role.ENCARGADO);
        Account ana = student();
        long id = equipment("Trípode desperfectos " + unique(), 5);
        long loanId = delivered(ana.id(), id, 2, TODAY, day(2));

        giveBack(encargado, loanId, items(item(id, line("CON_DESPERFECTOS", 1, "Rayón en la carcasa"),
                line("BUENO", 1, null)))).andExpect(status().isOk())
                .andExpect(jsonPath("$.loan.status").value("DEVUELTO"))
                // En el orden de la base: BUENO antes que CON_DESPERFECTOS.
                .andExpect(jsonPath("$.loan.items[0].returns[0].condition").value("BUENO"))
                .andExpect(jsonPath("$.loan.items[0].returns[1].condition").value("CON_DESPERFECTOS"))
                .andExpect(jsonPath("$.loan.items[0].returns[1].notes").value("Rayón en la carcasa"));

        assertThat(returnRows(loanId)).isEqualTo(2);
        assertThat(usage.retainedUnits(id, TODAY, day(2))).isZero();
        // El titular y el encargado ven el resultado en el detalle.
        for (Account viewer : List.of(ana, encargado)) {
            mvc.perform(as(get("/api/loans/" + loanId), viewer)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("DEVUELTO"))
                    .andExpect(jsonPath("$.returnedAt").value("2031-06-10T09:00:00-05:00"))
                    .andExpect(jsonPath("$.items[0].returns", hasSize(2)))
                    .andExpect(jsonPath("$.items[0].returns[1].notes").value("Rayón en la carcasa"));
        }
    }

    @Test
    void aLoanWithTwoEquipmentsIsReturnedInOneRequestAndTheDetailGroupsEachItem() throws Exception {
        Account encargado = account(Role.ENCARGADO);
        long first = equipment("Cámara devolución " + unique(), 4);
        long second = equipment("Micrófono devolución " + unique(), 4);
        long loanId = delivered(student().id(), first, 2, TODAY, day(1));
        insert("loan_items", Map.of("loan_id", loanId, "equipment_id", second, "quantity", 3));

        giveBack(encargado, loanId, items(
                item(second, line("BUENO", 2, null), line("CON_DESPERFECTOS", 1, "Cable cortado")),
                item(first, line("BUENO", 2, null)))).andExpect(status().isOk());

        mvc.perform(as(get("/api/loans/" + loanId), encargado)).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[?(@.equipmentId == " + first + ")].returns[*].quantity", contains(2)))
                .andExpect(jsonPath("$.items[?(@.equipmentId == " + second + ")].returns[*].quantity",
                        contains(2, 1)));
        assertThat(returnRows(loanId)).isEqualTo(3);
    }

    @Test
    void scenario5aReturningAnOverdueEndDateLoanReleasesTheRetentionOfFutureRanges() throws Exception {
        Account encargado = account(Role.ENCARGADO);
        long id = equipment("Trípode vencido " + unique(), 5);
        // Entregado hace 5 dias con fecha fin pasada, sin devolver: retiene 2 unidades de hoy en adelante.
        long loanId = delivered(student().id(), id, 2, day(-5), day(-3));
        assertThat(usage.retainedUnits(id, day(1), day(3))).isEqualTo(2);

        giveBack(encargado, loanId, items(item(id, line("BUENO", 2, null)))).andExpect(status().isOk())
                .andExpect(jsonPath("$.loan.status").value("DEVUELTO"));

        assertThat(usage.retainedUnits(id, day(1), day(3))).isZero();
    }

    @Test
    void scenario5bAnOverdueLoanCanBeReturned() throws Exception {
        Account encargado = account(Role.ENCARGADO);
        long id = equipment("Trípode vencido VENCIDO " + unique(), 5);
        long loanId = loan(student().id(), id, 2, "VENCIDO", day(-5), day(-3), day(-5).atTime(10, 0));

        giveBack(encargado, loanId, items(item(id, line("BUENO", 2, null)))).andExpect(status().isOk())
                .andExpect(jsonPath("$.loan.status").value("DEVUELTO"))
                .andExpect(jsonPath("$.loan.statusHistory[0].fromStatus").value("VENCIDO"));

        assertThat(usage.retainedUnits(id, TODAY, day(3))).isZero();
    }

    @Test
    void anAdminCanRegisterTheReturn() throws Exception {
        Account admin = account(Role.ADMIN);
        long id = equipment("Trípode devolución admin " + unique(), 3);
        long loanId = delivered(student().id(), id, 1, TODAY, day(1));

        giveBack(admin, loanId, items(item(id, line("BUENO", 1, null)))).andExpect(status().isOk());

        assertThat(jdbc.queryForObject("SELECT returned_by FROM loans WHERE id = ?", Long.class, loanId))
                .isEqualTo(admin.id());
    }

    @Test
    void theReturnPublishesTheStatusChangedEventWithTheReceiver() throws Exception {
        Account encargado = account(Role.ENCARGADO);
        Account ana = student();
        long id = equipment("Trípode devolución evento " + unique(), 3);
        long loanId = delivered(ana.id(), id, 1, TODAY, day(1));

        giveBack(encargado, loanId, items(item(id, line("BUENO", 1, null)))).andExpect(status().isOk());

        assertThat(events.stream(LoanStatusChangedEvent.class).filter(e -> e.loanId() == loanId).toList())
                .singleElement().satisfies(event -> {
                    assertThat(event.fromStatus()).isEqualTo("ENTREGADO");
                    assertThat(event.toStatus()).isEqualTo("DEVUELTO");
                    assertThat(event.studentId()).isEqualTo(ana.id());
                    assertThat(event.actorId()).isEqualTo(encargado.id());
                    assertThat(event.changedAt()).isEqualTo(NOW);
                    assertThat(event.closureReason()).isNull();
                });
    }

    @Test
    void theDetailOfAnUndeliveredOrUnreturnedLoanHasNoReturnLines() throws Exception {
        Account encargado = account(Role.ENCARGADO);
        long id = equipment("Trípode sin devolver " + unique(), 3);
        long loanId = delivered(student().id(), id, 1, TODAY, day(1));

        mvc.perform(as(get("/api/loans/" + loanId), encargado)).andExpect(status().isOk())
                .andExpect(jsonPath("$.returnedAt").doesNotExist())
                .andExpect(jsonPath("$.items[0].returns", hasSize(0)));
    }

    // ---------------------------------------------------------------- validacion

    @Test
    void scenario3DefectiveUnitsWithoutNotesAreRejectedAndNothingChanges() throws Exception {
        Account encargado = account(Role.ENCARGADO);
        long id = equipment("Trípode sin nota " + unique(), 3);
        long loanId = delivered(student().id(), id, 2, TODAY, day(1));

        for (String notes : new String[] {null, "   "}) {
            giveBack(encargado, loanId, items(item(id, line("BUENO", 1, null), line("CON_DESPERFECTOS", 1, notes))))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                    .andExpect(jsonPath("$.errors", hasSize(1)))
                    .andExpect(jsonPath("$.errors[0].field").value("items[0].lines[1].notes"))
                    .andExpect(jsonPath("$.errors[0].message").value("La observación es obligatoria"));
        }
        assertThat(statusOf(loanId)).isEqualTo("ENTREGADO");
        assertThat(returnRows(loanId)).isZero();
        assertThat(historyCount(loanId)).isZero();
    }

    @Test
    void scenario3bQuantitiesThatDoNotAddUpAreRejectedAndNothingChanges() throws Exception {
        Account encargado = account(Role.ENCARGADO);
        long id = equipment("Trípode suma " + unique(), 3);
        long loanId = delivered(student().id(), id, 2, TODAY, day(1));

        for (String body : new String[] {items(item(id, line("BUENO", 1, null))),
                items(item(id, line("BUENO", 2, null), line("CON_DESPERFECTOS", 1, "Rayón")))}) {
            giveBack(encargado, loanId, body).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("RETURN_QUANTITIES_MISMATCH"))
                    .andExpect(jsonPath("$.detail").value(MISMATCH));
        }
        assertThat(statusOf(loanId)).isEqualTo("ENTREGADO");
        assertThat(returnRows(loanId)).isZero();
    }

    @Test
    void anEquipmentOfTheLoanMissingFromTheRequestDoesNotMatchEither() throws Exception {
        Account encargado = account(Role.ENCARGADO);
        long first = equipment("Cámara faltante " + unique(), 4);
        long second = equipment("Micrófono faltante " + unique(), 4);
        long loanId = delivered(student().id(), first, 1, TODAY, day(1));
        insert("loan_items", Map.of("loan_id", loanId, "equipment_id", second, "quantity", 1));

        giveBack(encargado, loanId, items(item(first, line("BUENO", 1, null)))).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("RETURN_QUANTITIES_MISMATCH"));
        assertThat(statusOf(loanId)).isEqualTo("ENTREGADO");
    }

    @Test
    void anEquipmentThatIsNotInTheLoanIsAFieldError() throws Exception {
        Account encargado = account(Role.ENCARGADO);
        long id = equipment("Trípode propio " + unique(), 3);
        long other = equipment("Trípode ajeno " + unique(), 3);
        long loanId = delivered(student().id(), id, 1, TODAY, day(1));

        giveBack(encargado, loanId, items(item(id, line("BUENO", 1, null)), item(other, line("BUENO", 1, null))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors[0].field").value("items[1].equipmentId"))
                .andExpect(jsonPath("$.errors[0].message").value("El equipo no pertenece al préstamo"));
    }

    @Test
    void repeatedEquipmentOrConditionAreFieldErrors() throws Exception {
        Account encargado = account(Role.ENCARGADO);
        long id = equipment("Trípode repetido " + unique(), 3);
        long loanId = delivered(student().id(), id, 2, TODAY, day(1));

        giveBack(encargado, loanId, items(item(id, line("BUENO", 1, null), line("BUENO", 1, null))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("items[0].lines[1].condition"))
                .andExpect(jsonPath("$.errors[0].message").value("Cada condición solo puede aparecer una vez"));
        giveBack(encargado, loanId, items(item(id, line("BUENO", 1, null)), item(id, line("BUENO", 1, null))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("items[1].equipmentId"))
                .andExpect(jsonPath("$.errors[0].message").value("Cada equipo solo puede aparecer una vez"));
        assertThat(statusOf(loanId)).isEqualTo("ENTREGADO");
    }

    @Test
    void emptyItemsAndInvalidQuantitiesAreValidationErrors() throws Exception {
        Account encargado = account(Role.ENCARGADO);
        long id = equipment("Trípode forma " + unique(), 3);
        long loanId = delivered(student().id(), id, 1, TODAY, day(1));

        giveBack(encargado, loanId, "{\"items\":[]}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("items"))
                .andExpect(jsonPath("$.errors[0].message").value("Este campo es obligatorio"));
        giveBack(encargado, loanId, items(item(id, line("BUENO", 0, null)))).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("items[0].lines[0].quantity"))
                .andExpect(jsonPath("$.errors[0].message").value("La cantidad debe ser al menos 1"));
    }

    @Test
    void unknownConditionsAreMalformed() throws Exception {
        Account encargado = account(Role.ENCARGADO);
        long id = equipment("Trípode dañado " + unique(), 3);
        long loanId = delivered(student().id(), id, 1, TODAY, day(1));

        for (String condition : new String[] {"DAÑADO", "bueno", "ROTO"}) {
            giveBack(encargado, loanId, items(item(id, line(condition, 1, "Pantalla rota"))))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"))
                    .andExpect(jsonPath("$.detail").value("La solicitud no tiene un formato válido"));
        }
        giveBack(encargado, loanId, "{no es json").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));
        assertThat(statusOf(loanId)).isEqualTo("ENTREGADO");
        assertThat(returnRows(loanId)).isZero();
    }

    // ---------------------------------------------------------------- estado, permisos y no encontrado

    @Test
    void scenario4AnApprovedLoanCannotBeReturned() throws Exception {
        Account encargado = account(Role.ENCARGADO);
        long id = equipment("Trípode no entregado " + unique(), 3);
        long loanId = approved(student().id(), id, 1, TODAY, day(1));

        giveBack(encargado, loanId, items(item(id, line("BUENO", 1, null)))).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("LOAN_NOT_DELIVERED"))
                .andExpect(jsonPath("$.detail").value(NOT_DELIVERED));
        assertThat(statusOf(loanId)).isEqualTo("APROBADO");
        assertThat(returnRows(loanId)).isZero();
    }

    @Test
    void loansInAnyOtherStateAreNotDeliveredEither() throws Exception {
        Account encargado = account(Role.ENCARGADO);
        long id = equipment("Trípode otros estados " + unique(), 3);
        Account ana = student();
        List<Long> loans = List.of(
                loan(ana.id(), id, 1, "SOLICITADO", day(3), day(4), null),
                loan(ana.id(), id, 1, "CANCELADO", day(3), day(4), null),
                loan(ana.id(), id, 1, "RECHAZADO_MANUAL", day(3), day(4), null),
                loan(ana.id(), id, 1, "DEVUELTO", day(-3), day(-2), day(-3).atTime(10, 0)));
        for (long loanId : loans) {
            giveBack(encargado, loanId, items(item(id, line("BUENO", 1, null)))).andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("LOAN_NOT_DELIVERED"));
        }
    }

    @Test
    void anAlreadyReturnedLoanCannotBeReturnedAgain() throws Exception {
        Account encargado = account(Role.ENCARGADO);
        long id = equipment("Trípode doble devolución " + unique(), 3);
        long loanId = delivered(student().id(), id, 1, TODAY, day(1));
        giveBack(encargado, loanId, items(item(id, line("BUENO", 1, null)))).andExpect(status().isOk());

        giveBack(encargado, loanId, items(item(id, line("BUENO", 1, null)))).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("LOAN_NOT_DELIVERED"));
        assertThat(returnRows(loanId)).isEqualTo(1);
        assertThat(historyCount(loanId)).isEqualTo(1);
    }

    @Test
    void scenario6AStudentCannotReturnEvenOwnLoans() throws Exception {
        Account ana = student();
        long id = equipment("Trípode permisos " + unique(), 3);
        long loanId = delivered(ana.id(), id, 1, TODAY, day(1));

        giveBack(ana, loanId, items(item(id, line("BUENO", 1, null)))).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ACCESS_DENIED"))
                .andExpect(jsonPath("$.detail").value("Acceso denegado"));
        assertThat(statusOf(loanId)).isEqualTo("ENTREGADO");
    }

    @Test
    void aRequestWithoutTokenIsUnauthorized() throws Exception {
        mvc.perform(post("/api/loans/1/return").contentType(MediaType.APPLICATION_JSON)
                .content(items(item(1, line("BUENO", 1, null))))).andExpect(status().isUnauthorized());
    }

    @Test
    void anUnknownLoanIsNotFound() throws Exception {
        giveBack(account(Role.ENCARGADO), 999_999_999L, items(item(1, line("BUENO", 1, null))))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("LOAN_NOT_FOUND"));
    }

    // ---------------------------------------------------------------- concurrencia

    @Test
    void twoSimultaneousReturnsOfTheSameLoanReturnItExactlyOnce() throws Exception {
        long id = equipment("Trípode devolución doble " + unique(), 5);
        long loanId = delivered(student().id(), id, 2, TODAY, day(2));
        Account first = account(Role.ENCARGADO);
        Account second = account(Role.ENCARGADO);
        String body = items(item(id, line("BUENO", 1, null), line("CON_DESPERFECTOS", 1, "Rayón")));

        List<MvcResult> results = race(List.of(
                () -> mvc.perform(as(post("/api/loans/" + loanId + "/return"), first)
                        .contentType(MediaType.APPLICATION_JSON).content(body)).andReturn(),
                () -> mvc.perform(as(post("/api/loans/" + loanId + "/return"), second)
                        .contentType(MediaType.APPLICATION_JSON).content(body)).andReturn()));

        assertThat(results.stream().map(r -> r.getResponse().getStatus()).sorted().toList()).containsExactly(200, 409);
        MvcResult loser = results.stream().filter(r -> r.getResponse().getStatus() == 409).findFirst().orElseThrow();
        assertThat(loser.getResponse().getContentAsString()).contains("LOAN_NOT_DELIVERED");
        assertThat(statusOf(loanId)).isEqualTo("DEVUELTO");
        assertThat(returnRows(loanId)).isEqualTo(2);
        assertThat(historyCount(loanId)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT version FROM loans WHERE id = ?", Long.class, loanId)).isEqualTo(1L);
        assertThat(usage.retainedUnits(id, TODAY, day(2))).isZero();
    }

    // ---------------------------------------------------------------- PLAB-22 (HU-05d)

    private int totalOf(long equipmentId) {
        return jdbc.queryForObject("SELECT total_units FROM equipment WHERE id = ?", Integer.class, equipmentId);
    }

    @Test
    void plab22Scenario1DamagedUnitsLowerTheTotalAndDoNotComeBack() throws Exception {
        Account encargado = account(Role.ENCARGADO);
        long id = equipment("Portátil dañado " + unique(), 5);
        long loanId = delivered(student().id(), id, 2, TODAY, day(2));

        giveBack(encargado, loanId, items(item(id, line("DANADO", 2, "Pantalla rota")))).andExpect(status().isOk())
                .andExpect(jsonPath("$.loan.status").value("DEVUELTO"))
                .andExpect(jsonPath("$.loan.items[0].returns[0].condition").value("DANADO"))
                .andExpect(jsonPath("$.affectedApprovedLoans", hasSize(0)));

        assertThat(totalOf(id)).isEqualTo(3);
        assertThat(usage.retainedUnits(id, TODAY, day(2))).isZero();
    }

    @Test
    void plab22Scenario2AMixedReturnLeavesFourAvailableOutOfFour() throws Exception {
        Account encargado = account(Role.ENCARGADO);
        long id = equipment("Portátil mixto " + unique(), 5);
        long loanId = delivered(student().id(), id, 2, TODAY, day(2));

        giveBack(encargado, loanId, items(item(id, line("BUENO", 1, null), line("DANADO", 1, "Teclado roto"))))
                .andExpect(status().isOk());

        assertThat(totalOf(id)).isEqualTo(4);
        mvc.perform(as(get("/api/equipment").param("q", "Portátil mixto").param("from", TODAY.toString())
                .param("to", day(2).toString()), encargado)).andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].totalUnits").value(4))
                .andExpect(jsonPath("$.content[0].availableUnits").value(4));
    }

    @Test
    void plab22Scenario3MissingNotesOnDamagedUnitsChangeNothing() throws Exception {
        Account encargado = account(Role.ENCARGADO);
        long id = equipment("Portátil sin nota " + unique(), 5);
        long loanId = delivered(student().id(), id, 1, TODAY, day(2));

        giveBack(encargado, loanId, items(item(id, line("DANADO", 1, null)))).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].message").value("La observación es obligatoria"));

        assertThat(statusOf(loanId)).isEqualTo("ENTREGADO");
        assertThat(totalOf(id)).isEqualTo(5);
    }

    @Test
    void plab22Scenario4TotalZeroIsReportedByTheCatalogWithoutNegativeAvailability() throws Exception {
        Account encargado = account(Role.ENCARGADO);
        long id = equipment("Cámara perdida " + unique(), 2);
        long loanId = delivered(student().id(), id, 2, TODAY, day(2));

        giveBack(encargado, loanId, items(item(id, line("PERDIDO", 2, "Extravío")))).andExpect(status().isOk());

        assertThat(totalOf(id)).isZero();
        mvc.perform(as(get("/api/equipment").param("q", "Cámara perdida").param("from", TODAY.toString())
                .param("to", day(2).toString()), encargado)).andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].totalUnits").value(0))
                .andExpect(jsonPath("$.content[0].availableUnits").value(0));
        mvc.perform(as(get("/api/equipment/inventory").param("q", "Cámara perdida"), encargado))
                .andExpect(status().isOk()).andExpect(jsonPath("$.content[0].totalUnits").value(0));
    }

    @Test
    void plab22Scenario5AnApprovedLoanWithMoreUnitsThanTheNewTotalIsListedAndNotRejected() throws Exception {
        Account encargado = account(Role.ENCARGADO);
        Account luis = student();
        long id = equipment("Cámara afectada " + unique(), 2);
        long loanId = delivered(student().id(), id, 2, TODAY, day(1));
        long affected = approved(luis.id(), id, 2, day(5), day(6));
        long fits = approved(student().id(), id, 1, day(7), day(8));

        giveBack(encargado, loanId, items(item(id, line("BUENO", 1, null), line("PERDIDO", 1, "Extravío"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.loan.status").value("DEVUELTO"))
                .andExpect(jsonPath("$.affectedApprovedLoans", hasSize(1)))
                .andExpect(jsonPath("$.affectedApprovedLoans[0].id").value(affected))
                .andExpect(jsonPath("$.affectedApprovedLoans[0].status").value("APROBADO"))
                .andExpect(jsonPath("$.affectedApprovedLoans[0].items[0].quantity").value(2));

        assertThat(totalOf(id)).isEqualTo(1);
        assertThat(statusOf(affected)).isEqualTo("APROBADO");
        assertThat(statusOf(fits)).isEqualTo("APROBADO");
    }

    @Test
    void plab22AnApprovedLoanWithAnExpiredPickupDeadlineIsNotListedAsAffected() throws Exception {
        Account encargado = account(Role.ENCARGADO);
        long id = equipment("Cámara plazo vencido " + unique(), 2);
        long loanId = delivered(student().id(), id, 2, TODAY, day(1));
        loan(student().id(), id, 2, "APROBADO", day(-3), day(-2), NOW.minusHours(1));

        giveBack(encargado, loanId, items(item(id, line("BUENO", 1, null), line("DANADO", 1, "Rota"))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.affectedApprovedLoans", hasSize(0)));
    }

    @Test
    void plab22DamagedUnitsOfAnEquipmentInMaintenanceStillLowerTheTotal() throws Exception {
        Account encargado = account(Role.ENCARGADO);
        long id = equipment("Cámara mantenimiento " + unique(), 3, "MANTENIMIENTO");
        long loanId = delivered(student().id(), id, 1, TODAY, day(1));

        giveBack(encargado, loanId, items(item(id, line("DANADO", 1, "Rota")))).andExpect(status().isOk());

        assertThat(totalOf(id)).isEqualTo(2);
    }

    @Test
    void plab22AStudentCannotReturnDamagedUnits() throws Exception {
        Account ana = student();
        long id = equipment("Cámara permisos " + unique(), 2);
        long loanId = delivered(ana.id(), id, 1, TODAY, day(1));

        giveBack(ana, loanId, items(item(id, line("DANADO", 1, "Rota")))).andExpect(status().isForbidden());

        assertThat(totalOf(id)).isEqualTo(2);
        assertThat(statusOf(loanId)).isEqualTo("ENTREGADO");
    }

    @Test
    void plab22TwoSimultaneousReturnsOfTheSameEquipmentSubtractBoth() throws Exception {
        long id = equipment("Cámara concurrente " + unique(), 5);
        long first = delivered(student().id(), id, 2, TODAY, day(1));
        long second = delivered(student().id(), id, 2, TODAY, day(1));
        Account one = account(Role.ENCARGADO);
        Account two = account(Role.ENCARGADO);

        List<MvcResult> results = race(List.of(
                () -> mvc.perform(as(post("/api/loans/" + first + "/return"), one)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(items(item(id, line("DANADO", 2, "Rota"))))).andReturn(),
                () -> mvc.perform(as(post("/api/loans/" + second + "/return"), two)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(items(item(id, line("PERDIDO", 2, "Extravío"))))).andReturn()));

        assertThat(results.stream().map(r -> r.getResponse().getStatus())).containsExactly(200, 200);
        assertThat(totalOf(id)).isEqualTo(1);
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
