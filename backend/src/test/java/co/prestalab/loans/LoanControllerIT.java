package co.prestalab.loans;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import co.prestalab.shared.security.Role;
import com.jayway.jsonpath.JsonPath;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

/**
 * PLAB-60 (HU-04) sobre el contexto completo con MySQL 8 real: los 16 escenarios de la historia, los roles, el detalle
 * ajeno (404 para un ESTUDIANTE) y "Mis préstamos". Los prestamos previos se insertan por SQL en cada estado.
 */
class LoanControllerIT extends AbstractLoanIT {

    private ResultActions create(Account account, String body) throws Exception {
        return mvc.perform(as(post("/api/loans").contentType(MediaType.APPLICATION_JSON).content(body), account));
    }

    private ResultActions create(Account account, java.time.LocalDate start, java.time.LocalDate end, long equipmentId,
            int quantity) throws Exception {
        return create(account, body(start, end, equipmentId, quantity));
    }

    private static String problemOf(ResultActions result) throws Exception {
        return result.andReturn().getResponse().getContentAsString();
    }

    // ---------------------------------------------------------------- escenarios 1 y 4: creacion correcta

    @Test
    void scenario1CreatesTheLoanInSolicitadoWithItsItemsAndTheFirstHistoryRow() throws Exception {
        Account ana = student();
        long id = equipment("Cámara Canon " + unique(), 3);

        MvcResult result = create(ana, day(2), day(4), id, 2)
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", matchesPattern("/api/loans/\\d+")))
                .andExpect(jsonPath("$.status").value("SOLICITADO"))
                .andExpect(jsonPath("$.startDate").value(day(2).toString()))
                .andExpect(jsonPath("$.endDate").value(day(4).toString()))
                .andExpect(jsonPath("$.effectiveEndDate").value(nullValue()))
                .andExpect(jsonPath("$.requester").value("Cuenta ESTUDIANTE"))
                .andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].equipmentId").value(id))
                .andExpect(jsonPath("$.items[0].quantity").value(2))
                .andExpect(jsonPath("$.pickupDeadline").value(nullValue()))
                .andExpect(jsonPath("$.approvedAt").value(nullValue()))
                .andExpect(jsonPath("$.closureNote").value(nullValue()))
                .andExpect(jsonPath("$.createdAt").value("2031-06-10T09:00:00-05:00"))
                .andExpect(jsonPath("$.statusHistory", hasSize(1)))
                .andExpect(jsonPath("$.statusHistory[0].fromStatus").value(nullValue()))
                .andExpect(jsonPath("$.statusHistory[0].toStatus").value("SOLICITADO"))
                .andExpect(jsonPath("$.statusHistory[0].changedAt").value("2031-06-10T09:00:00-05:00"))
                .andExpect(jsonPath("$.statusHistory[0].changedBy").value("Cuenta ESTUDIANTE"))
                .andReturn();

        long loanId = ((Number) JsonPath.read(result.getResponse().getContentAsString(), "$.id")).longValue();
        assertThat(result.getResponse().getHeader("Location")).isEqualTo("/api/loans/" + loanId);
        Map<String, Object> row = jdbc.queryForMap("SELECT student_id, status, created_at FROM loans WHERE id = ?", loanId);
        assertThat(row.get("student_id")).isEqualTo(ana.id());
        assertThat(row.get("status")).isEqualTo("SOLICITADO");
        assertThat(row.get("created_at")).isEqualTo(NOW);
        assertThat(jdbc.queryForList("SELECT equipment_id, quantity FROM loan_items WHERE loan_id = ?", loanId))
                .singleElement().satisfies(item -> {
                    assertThat(item.get("equipment_id")).isEqualTo(id);
                    assertThat(item.get("quantity")).isEqualTo(2);
                });
        assertThat(jdbc.queryForList("SELECT from_status, to_status, changed_by, changed_at FROM loan_status_history "
                + "WHERE loan_id = ?", loanId)).singleElement().satisfies(entry -> {
                    assertThat(entry.get("from_status")).isNull();
                    assertThat(entry.get("to_status")).isEqualTo("SOLICITADO");
                    assertThat(entry.get("changed_by")).isEqualTo(ana.id());
                    assertThat(entry.get("changed_at")).isEqualTo(NOW);
                });
    }

    @Test
    void aSolicitudDoesNotRetainUnits() throws Exception {
        Account ana = student();
        String name = "Proyector " + unique();
        long id = equipment(name, 3);

        create(ana, day(2), day(4), id, 3).andExpect(status().isCreated());

        // RN-04.5: la disponibilidad sigue intacta hasta que se apruebe.
        mvc.perform(as(get("/api/equipment").param("q", name).param("from", day(2).toString())
                .param("to", day(4).toString()), ana)).andExpect(jsonPath("$.content[?(@.id==" + id + ")].availableUnits")
                        .value(3));
    }

    @Test
    void scenario4ARangeOfSevenDaysStartingTodayIsAccepted() throws Exception {
        Account ana = student();
        long id = equipment("Tripode " + unique(), 3);

        create(ana, day(0), day(6), id, 1).andExpect(status().isCreated());
    }

    // ---------------------------------------------------------------- escenarios 2 y 7: unidades

    @Test
    void scenario2NotEnoughUnitsRejectsWithTheAvailableQuantityAndCreatesNothing() throws Exception {
        Account ana = student();
        long id = equipment("Osciloscopio " + unique(), 3);
        approved(student().id(), id, 2, day(3), day(4));

        ResultActions result = create(ana, day(2), day(4), id, 2);

        result.andExpect(status().isConflict())
                .andExpect(header().string("Content-Type", "application/problem+json"))
                .andExpect(jsonPath("$.code").value("INSUFFICIENT_UNITS"))
                .andExpect(jsonPath("$.detail").value("Unidades insuficientes"))
                .andExpect(jsonPath("$.instance").value("/api/loans"))
                .andExpect(jsonPath("$.requestId").isNotEmpty())
                .andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].equipmentId").value(id))
                .andExpect(jsonPath("$.items[0].requested").value(2))
                .andExpect(jsonPath("$.items[0].available").value(1))
                .andExpect(jsonPath("$.items[0].name").value(org.hamcrest.Matchers.startsWith("Osciloscopio")));
        assertThat(loanCount(ana.id())).isZero();
    }

    @Test
    void scenario7WithSeveralEquipmentOneWithoutUnitsCreatesNoPart() throws Exception {
        Account ana = student();
        long a = equipment("Cable HDMI " + unique(), 5);
        long b = equipment("Adaptador " + unique(), 1);
        approved(student().id(), b, 1, day(2), day(3));
        String body = "{\"startDate\":\"" + day(2) + "\",\"endDate\":\"" + day(3) + "\",\"items\":["
                + "{\"equipmentId\":" + a + ",\"quantity\":2},{\"equipmentId\":" + b + ",\"quantity\":1}]}";

        create(ana, body).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INSUFFICIENT_UNITS"))
                .andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].equipmentId").value(b))
                .andExpect(jsonPath("$.items[0].available").value(0));

        assertThat(loanCount(ana.id())).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM loan_items WHERE equipment_id = ?", Long.class, a))
                .isZero();
    }

    @Test
    void aDeliveredOrOverdueLoanRetainsUnitsEvenAfterItsEndDate() throws Exception {
        Account ana = student();
        long id = equipment("Microscopio " + unique(), 2);
        loan(student().id(), id, 2, "ENTREGADO", day(-5), day(-2), day(-5).atTime(10, 0));

        create(ana, day(1), day(2), id, 1).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INSUFFICIENT_UNITS"))
                .andExpect(jsonPath("$.items[0].available").value(0));
    }

    @Test
    void anApprovedLoanWhosePickupDeadlineAlreadyPassedNoLongerRetains() throws Exception {
        Account ana = student();
        long id = equipment("Multimetro " + unique(), 1);
        loan(student().id(), id, 1, "APROBADO", day(0), day(2), day(0).atTime(8, 30));

        create(ana, day(0), day(2), id, 1).andExpect(status().isCreated());
    }

    // ---------------------------------------------------------------- escenario 8: equipo no disponible

    @Test
    void scenario8AnEquipmentInMaintenanceIsUnavailable() throws Exception {
        Account ana = student();
        long id = equipment("Soldador " + unique(), 3, "MANTENIMIENTO");

        create(ana, day(2), day(3), id, 1).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("EQUIPMENT_UNAVAILABLE"))
                .andExpect(jsonPath("$.detail").value("Equipo no disponible"));

        assertThat(loanCount(ana.id())).isZero();
    }

    @Test
    void aRetiredOrUnknownEquipmentIsUnavailableToo() throws Exception {
        Account ana = student();
        long retired = equipment("Taladro " + unique(), 3);
        jdbc.update("UPDATE equipment SET deleted_at = ? WHERE id = ?", NOW.minusDays(1), retired);

        create(ana, day(2), day(3), retired, 1).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("EQUIPMENT_UNAVAILABLE"));
        create(ana, day(2), day(3), 987_654_321L, 1).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("EQUIPMENT_UNAVAILABLE"));

        assertThat(loanCount(ana.id())).isZero();
    }

    // ---------------------------------------------------------------- escenarios 3, 5, 6 y 9: validacion

    @Test
    void scenario3ARangeOfEightDaysIsRejectedOnEndDate() throws Exception {
        Account ana = student();
        long id = equipment("Router " + unique(), 3);

        create(ana, day(1), day(8), id, 1).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors[0].field").value("endDate"))
                .andExpect(jsonPath("$.errors[0].message").value("El rango máximo es de 7 días"));
        assertThat(loanCount(ana.id())).isZero();
    }

    @Test
    void scenario5AnEndBeforeTheStartIsRejected() throws Exception {
        Account ana = student();
        long id = equipment("Switch " + unique(), 3);

        create(ana, day(3), day(1), id, 1).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("endDate"))
                .andExpect(jsonPath("$.errors[0].message").value("La fecha fin no puede ser anterior a la fecha inicio"));
    }

    @Test
    void scenario6AStartInThePastIsRejected() throws Exception {
        Account ana = student();
        long id = equipment("Laptop " + unique(), 3);

        create(ana, day(-1), day(1), id, 1).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("startDate"))
                .andExpect(jsonPath("$.errors[0].message").value("La fecha de inicio no puede ser anterior a hoy"));
    }

    @Test
    void scenario9AQuantityOfZeroIsRejected() throws Exception {
        Account ana = student();
        long id = equipment("Teclado " + unique(), 3);

        create(ana, day(1), day(2), id, 0).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("items[0].quantity"))
                .andExpect(jsonPath("$.errors[0].message").value("La cantidad debe ser al menos 1"));
        assertThat(loanCount(ana.id())).isZero();
    }

    @Test
    void aRequestWithoutItemsOrWithARepeatedEquipmentIsRejected() throws Exception {
        Account ana = student();
        long id = equipment("Mouse " + unique(), 3);

        create(ana, "{\"startDate\":\"" + day(1) + "\",\"endDate\":\"" + day(2) + "\",\"items\":[]}")
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].field").value("items"));
        create(ana, "{\"startDate\":\"" + day(1) + "\",\"endDate\":\"" + day(2) + "\",\"items\":["
                + "{\"equipmentId\":" + id + ",\"quantity\":1},{\"equipmentId\":" + id + ",\"quantity\":1}]}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("items[1].equipmentId"))
                .andExpect(jsonPath("$.errors[0].message").value("Cada equipo solo puede aparecer una vez"));
        create(ana, "no es json").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));
        assertThat(loanCount(ana.id())).isZero();
    }

    // ---------------------------------------------------------------- escenarios 12 a 16: limite de 3

    @Test
    void scenario12TheThirdLoanInProgressIsAllowed() throws Exception {
        Account ana = student();
        long id = equipment("Pantalla " + unique(), 9);
        pending(ana.id(), id);
        pending(ana.id(), id);

        create(ana, day(2), day(3), id, 1).andExpect(status().isCreated());

        assertThat(inProgressCount(ana.id())).isEqualTo(3);
    }

    @Test
    void scenario13TheFourthLoanInProgressIsRejectedWhateverTheirStates() throws Exception {
        Account ana = student();
        long id = equipment("Bocina " + unique(), 9);
        loan(ana.id(), id, 1, "SOLICITADO", day(5), day(6), null);
        loan(ana.id(), id, 1, "APROBADO", day(0), day(2), day(0).atTime(15, 0));
        loan(ana.id(), id, 1, "ENTREGADO", day(-1), day(1), day(-1).atTime(10, 0));

        create(ana, day(8), day(9), id, 1).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("LOAN_LIMIT_REACHED"))
                .andExpect(jsonPath("$.detail").value("Ya tienes 3 préstamos en curso"))
                .andExpect(jsonPath("$.requestId").isNotEmpty());

        assertThat(loanCount(ana.id())).isEqualTo(3);
    }

    @Test
    void scenarios14To16AReturnedRejectedOrCancelledLoanFreesTheSlot() throws Exception {
        long id = equipment("Cargador " + unique(), 20);
        for (String freed : List.of("DEVUELTO", "RECHAZADO_MANUAL", "CANCELADO")) {
            Account ana = student();
            pending(ana.id(), id);
            pending(ana.id(), id);
            if (freed.equals("DEVUELTO")) {
                loan(ana.id(), id, 1, "DEVUELTO", day(-3), day(-2), day(-3).atTime(10, 0));
            } else {
                loan(ana.id(), id, 1, freed, day(2), day(3), null);
            }

            create(ana, day(8), day(9), id, 1).andExpect(status().isCreated());
        }
    }

    @Test
    void aStaleSolicitadoOrAnExpiredApprovedLoanDoesNotCountForTheLimit() throws Exception {
        Account ana = student();
        long id = equipment("Lampara " + unique(), 20);
        pending(ana.id(), id);
        loan(ana.id(), id, 1, "SOLICITADO", day(-2), day(-1), null);
        loan(ana.id(), id, 1, "APROBADO", day(0), day(0), day(0).atTime(8, 30));

        create(ana, day(8), day(9), id, 1).andExpect(status().isCreated());
    }

    @Test
    void anOverdueLoanBlocksNewRequestsEvenWithRoomInTheLimit() throws Exception {
        long id = equipment("Cable USB " + unique(), 20);
        Account vencido = student();
        loan(vencido.id(), id, 1, "VENCIDO", day(-5), day(-3), day(-5).atTime(10, 0));
        Account atrasado = student();
        loan(atrasado.id(), id, 1, "ENTREGADO", day(-5), day(-3), day(-5).atTime(10, 0));

        for (Account account : List.of(vencido, atrasado)) {
            create(account, day(2), day(3), id, 1).andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("OVERDUE_LOAN_PENDING"))
                    .andExpect(jsonPath("$.detail").value("Tienes un préstamo vencido pendiente de devolución"));
        }
    }

    // ---------------------------------------------------------------- roles y sesion

    @Test
    void onlyAStudentCanRequest() throws Exception {
        long id = equipment("Impresora " + unique(), 3);
        for (Role role : List.of(Role.ENCARGADO, Role.ADMIN)) {
            Account other = account(role);
            create(other, day(2), day(3), id, 1).andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value("ACCESS_DENIED"))
                    .andExpect(jsonPath("$.detail").value("Acceso denegado"));
        }
        mvc.perform(post("/api/loans").contentType(MediaType.APPLICATION_JSON).content(body(day(2), day(3), id, 1)))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
    }

    @Test
    void anAccountDeactivatedBeforeTheRequestGetsSessionInvalidatedAndNothingIsCreated() throws Exception {
        Account ana = student();
        long id = equipment("Escaner " + unique(), 3);
        jdbc.update("UPDATE users SET deleted_at = ? WHERE id = ?", NOW, ana.id());

        create(ana, day(2), day(3), id, 1).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("SESSION_INVALIDATED"));

        assertThat(loanCount(ana.id())).isZero();
    }

    // ---------------------------------------------------------------- escenarios 10 y 11: mis prestamos y detalle

    @Test
    void scenario10IListMyLoansNewestFirstWithOnlyMine() throws Exception {
        Account ana = student();
        Account luis = student();
        long id = equipment("Camara " + unique(), 20);
        long oldest = loan(ana.id(), id, 1, "DEVUELTO", day(-9), day(-8), day(-9).atTime(10, 0));
        long newest = pending(ana.id(), id);
        long middle = loan(ana.id(), id, 2, "SOLICITADO", day(5), day(6), null);
        pending(luis.id(), id);
        jdbc.update("UPDATE loans SET created_at = ? WHERE id = ?", NOW.minusDays(5), oldest);
        jdbc.update("UPDATE loans SET created_at = ? WHERE id = ?", NOW.minusMinutes(2), middle);
        jdbc.update("UPDATE loans SET created_at = ? WHERE id = ?", NOW.minusMinutes(1), newest);

        mvc.perform(as(get("/api/loans/mine"), ana)).andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(3))
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(20))
                .andExpect(jsonPath("$.content[0].id").value(newest))
                .andExpect(jsonPath("$.content[1].id").value(middle))
                .andExpect(jsonPath("$.content[2].id").value(oldest))
                .andExpect(jsonPath("$.content[0].status").value("SOLICITADO"))
                .andExpect(jsonPath("$.content[0].requester").value("Cuenta ESTUDIANTE"))
                .andExpect(jsonPath("$.content[1].items[0].quantity").value(2))
                .andExpect(jsonPath("$.content[1].items[0].name").value(org.hamcrest.Matchers.startsWith("Camara")))
                .andExpect(jsonPath("$.content[0].closureNote").value(nullValue()));
    }

    @Test
    void myLoansPaginateAndFilterByStatus() throws Exception {
        Account ana = student();
        long id = equipment("Lente " + unique(), 20);
        for (int i = 0; i < 3; i++) {
            long loanId = pending(ana.id(), id);
            jdbc.update("UPDATE loans SET created_at = ? WHERE id = ?", NOW.minusMinutes(10 - i), loanId);
        }
        loan(ana.id(), id, 1, "DEVUELTO", day(-3), day(-2), day(-3).atTime(10, 0));

        mvc.perform(as(get("/api/loans/mine").param("size", "2").param("page", "1"), ana))
                .andExpect(jsonPath("$.content", hasSize(2))).andExpect(jsonPath("$.totalElements").value(4))
                .andExpect(jsonPath("$.totalPages").value(2));
        mvc.perform(as(get("/api/loans/mine").param("status", "SOLICITADO"), ana))
                .andExpect(jsonPath("$.totalElements").value(3));
        mvc.perform(as(get("/api/loans/mine").param("status", "DEVUELTO"), ana))
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].status").value("DEVUELTO"));
        mvc.perform(as(get("/api/loans/mine").param("status", "CANCELADO"), ana))
                .andExpect(jsonPath("$.totalElements").value(0)).andExpect(jsonPath("$.content", hasSize(0)));
        mvc.perform(as(get("/api/loans/mine").param("sort", "startDate,asc"), ana))
                .andExpect(jsonPath("$.content[0].status").value("DEVUELTO"));
    }

    @Test
    void myLoansRejectAnUnknownStatusAndAnOrderOutsideTheWhitelist() throws Exception {
        Account ana = student();

        mvc.perform(as(get("/api/loans/mine").param("status", "BAJA"), ana)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors[0].field").value("status"));
        mvc.perform(as(get("/api/loans/mine").param("sort", "studentId,asc"), ana)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("sort"));
    }

    @Test
    void myLoansAndEligibilityAreOnlyForStudents() throws Exception {
        for (Role role : List.of(Role.ENCARGADO, Role.ADMIN)) {
            Account other = account(role);
            mvc.perform(as(get("/api/loans/mine"), other)).andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
            mvc.perform(as(get("/api/loans/mine/eligibility"), other)).andExpect(status().isForbidden());
        }
        mvc.perform(get("/api/loans/mine")).andExpect(status().isUnauthorized());
    }

    @Test
    void scenario11ARejectedLoanShowsItsReasonInTheListAndInTheDetail() throws Exception {
        Account ana = student();
        long id = equipment("Mezclador " + unique(), 5);
        long rejected = loan(ana.id(), id, 1, "RECHAZADO_MANUAL", day(2), day(3), null);
        long unresolved = loan(ana.id(), id, 1, "SOLICITADO", day(-3), day(-2), null);
        jdbc.update("UPDATE loans SET status = 'RECHAZADO', closed_at = ?, closure_reason = 'SIN_RESOLVER_A_TIEMPO' "
                + "WHERE id = ?", day(-1).atTime(0, 5), unresolved);

        mvc.perform(as(get("/api/loans/mine").param("status", "RECHAZADO").param("sort", "startDate,desc"), ana))
                .andExpect(jsonPath("$.content[0].id").value(rejected))
                .andExpect(jsonPath("$.content[0].closureNote").value("Equipo reservado para examen"))
                .andExpect(jsonPath("$.content[1].closureNote").value("Sin resolver a tiempo"));
        mvc.perform(as(get("/api/loans/" + rejected), ana)).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("RECHAZADO"))
                .andExpect(jsonPath("$.closureReason").value("RECHAZO_MANUAL"))
                .andExpect(jsonPath("$.closureNote").value("Equipo reservado para examen"))
                .andExpect(jsonPath("$.closedAt").isNotEmpty());
    }

    @Test
    void theOwnerSeesTheDetailAndAStudentGetsA404ForSomeoneElsesLoan() throws Exception {
        Account ana = student();
        Account luis = student();
        long id = equipment("Grabadora " + unique(), 5);
        long loanId = ((Number) JsonPath.read(create(ana, day(2), day(3), id, 2).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString(), "$.id")).longValue();

        mvc.perform(as(get("/api/loans/" + loanId), ana)).andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(loanId))
                .andExpect(jsonPath("$.items[0].inventoryCode").isNotEmpty())
                .andExpect(jsonPath("$.statusHistory", hasSize(1)));
        mvc.perform(as(get("/api/loans/" + loanId), luis)).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("LOAN_NOT_FOUND"))
                .andExpect(jsonPath("$.detail").value("Préstamo no encontrado"));
        // Indistinguible de un préstamo que no existe.
        mvc.perform(as(get("/api/loans/987654321"), luis)).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("LOAN_NOT_FOUND"))
                .andExpect(jsonPath("$.detail").value("Préstamo no encontrado"));
    }

    @Test
    void staffAndAdminSeeAnyLoanAndAMissingOneIsA404() throws Exception {
        Account ana = student();
        long id = equipment("Consola " + unique(), 5);
        long loanId = pending(ana.id(), id);

        for (Role role : List.of(Role.ENCARGADO, Role.ADMIN)) {
            Account other = account(role);
            mvc.perform(as(get("/api/loans/" + loanId), other)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.id").value(loanId))
                    .andExpect(jsonPath("$.requester").value("Cuenta ESTUDIANTE"))
                    .andExpect(jsonPath("$.items[0].name").value(org.hamcrest.Matchers.startsWith("Consola")));
            mvc.perform(as(get("/api/loans/987654321"), other)).andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("LOAN_NOT_FOUND"));
        }
        mvc.perform(get("/api/loans/" + loanId)).andExpect(status().isUnauthorized());
    }

    @Test
    void theDetailOfAnExistingLoanOfARetiredEquipmentStillShowsItsName() throws Exception {
        Account ana = student();
        long id = equipment("Equipo retirado " + unique(), 5);
        long loanId = pending(ana.id(), id);
        jdbc.update("UPDATE equipment SET deleted_at = ? WHERE id = ?", NOW, id);

        mvc.perform(as(get("/api/loans/" + loanId), ana)).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].name").value(org.hamcrest.Matchers.startsWith("Equipo retirado")));
    }

    // ---------------------------------------------------------------- elegibilidad

    @Test
    void eligibilityReportsTheSlotsUsedAndTheOverdueBlock() throws Exception {
        Account ana = student();
        long id = equipment("Altavoz " + unique(), 5);

        mvc.perform(as(get("/api/loans/mine/eligibility"), ana)).andExpect(status().isOk())
                .andExpect(jsonPath("$.inProgressCount").value(0)).andExpect(jsonPath("$.limit").value(3))
                .andExpect(jsonPath("$.hasOverdueLoan").value(false));

        pending(ana.id(), id);
        loan(ana.id(), id, 1, "VENCIDO", day(-5), day(-3), day(-5).atTime(10, 0));
        loan(ana.id(), id, 1, "DEVUELTO", day(-8), day(-7), day(-8).atTime(10, 0));

        mvc.perform(as(get("/api/loans/mine/eligibility"), ana)).andExpect(status().isOk())
                .andExpect(jsonPath("$.inProgressCount").value(2)).andExpect(jsonPath("$.limit").value(3))
                .andExpect(jsonPath("$.hasOverdueLoan").value(true));
    }
}
