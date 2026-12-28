package co.prestalab.catalog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import co.prestalab.auth.entity.User;
import co.prestalab.auth.repository.UserRepository;
import co.prestalab.catalog.api.EquipmentUsageService;
import co.prestalab.catalog.repository.EquipmentRepository;
import co.prestalab.loans.domain.LoanStatus;
import co.prestalab.loans.domain.RetentionRange;
import co.prestalab.loans.repository.LoanRetentionRepository;
import co.prestalab.shared.security.Role;
import co.prestalab.support.AbstractMySqlIT;
import co.prestalab.support.MutableClock;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jayway.jsonpath.JsonPath;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * PLAB-57 (HU-03) sobre el contexto completo con MySQL 8 real: busqueda con disponibilidad, escenarios 1 a 9, roles y
 * unidades comprometidas reales (escenario 4 de HU-02a, A-5). Los prestamos se insertan por SQL en todos los estados.
 * El reloj es fijo: hoy es el 10 de junio de 2031 a las 09:00 en Bogota. Cada prueba crea sus equipos con un nombre
 * unico y filtra por el; nunca se borra nada.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles({"dev", "it-support"})
@Import(EquipmentAvailabilityIT.TestClockConfig.class)
class EquipmentAvailabilityIT extends AbstractMySqlIT {

    private static final String PASSWORD = "Clave2024";
    private static final ZoneId BOGOTA = ZoneId.of("America/Bogota");
    private static final LocalDate TODAY = LocalDate.of(2031, 6, 10);
    private static final LocalDateTime NOW = TODAY.atTime(9, 0);

    @TestConfiguration
    static class TestClockConfig {
        @Bean
        @Primary
        MutableClock testClock() {
            return new MutableClock(NOW.atZone(BOGOTA).toInstant(), BOGOTA);
        }
    }

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private UserRepository users;
    @Autowired
    private PasswordEncoder passwordEncoder;
    @Autowired
    private ObjectMapper json;
    @Autowired
    private EquipmentUsageService usage;
    @Autowired
    private MutableClock clock;
    @MockitoSpyBean
    private LoanRetentionRepository retention;
    @MockitoSpyBean
    private EquipmentRepository equipmentRepository;

    // ---------------------------------------------------------------- ayudas

    private static LocalDate day(int offset) {
        return TODAY.plusDays(offset);
    }

    private static String unique() {
        return UUID.randomUUID().toString().replace("-", "").substring(0, 10);
    }

    private String tokenOf(Role role) throws Exception {
        String email = "u" + UUID.randomUUID().toString().replace("-", "") + "@institucion.edu";
        users.saveAndFlush(User.provision("Cuenta " + role, email, passwordEncoder.encode(PASSWORD), role));
        MvcResult login = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("email", email, "password", PASSWORD)))).andReturn();
        assertThat(login.getResponse().getStatus()).as(login.getResponse().getContentAsString()).isEqualTo(200);
        return JsonPath.read(login.getResponse().getContentAsString(), "$.accessToken");
    }

    private long user(String role) {
        String email = "it." + UUID.randomUUID().toString().replace("-", "") + "@institucion.edu";
        return insert("users", Map.of("full_name", "Cuenta " + role, "email", email, "password_hash", "x",
                "role", role));
    }

    private long category(String name) {
        return jdbc.queryForObject("SELECT id FROM categories WHERE name = ?", Long.class, name);
    }

    private long equipment(String name, int units, String status, String categoryName) {
        String code = "AV-" + unique();
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("inventory_code", code);
        row.put("name", name);
        row.put("category_id", category(categoryName));
        row.put("total_units", units);
        row.put("status", status);
        return insert("equipment", row);
    }

    private long equipment(String name, int units) {
        return equipment(name, units, "DISPONIBLE", "Audiovisual");
    }

    private long insert(String table, Map<String, Object> values) {
        List<String> names = new ArrayList<>(values.keySet());
        String sql = "INSERT INTO " + table + " (" + String.join(", ", names) + ") VALUES ("
                + names.stream().map(n -> "?").collect(Collectors.joining(", ")) + ")";
        KeyHolder key = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            PreparedStatement ps = connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS);
            for (int i = 0; i < names.size(); i++) {
                ps.setObject(i + 1, values.get(names.get(i)));
            }
            return ps;
        }, key);
        return key.getKey().longValue();
    }

    private long student;
    private long staff;

    private void actors() {
        if (student == 0) {
            student = user("ESTUDIANTE");
            staff = user("ENCARGADO");
        }
    }

    private static LocalDateTime at(LocalDate date, int hour, int minute) {
        return date.atTime(hour, minute);
    }

    /** Inserta un prestamo con un unico item en el estado dado, con las fechas coherentes con los CHECK de V4. */
    private long loan(long equipmentId, int quantity, String status, LocalDate start, LocalDate end,
            LocalDateTime deadline) {
        actors();
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("student_id", student);
        row.put("status", status);
        row.put("start_date", start);
        row.put("end_date", end);
        switch (status) {
            case "SOLICITADO" -> { }
            case "APROBADO", "ENTREGADO", "VENCIDO", "DEVUELTO", "NO_RECOGIDO" -> {
                row.put("approved_at", start.minusDays(1).atTime(10, 0));
                row.put("approved_by", staff);
                row.put("pickup_deadline", deadline);
            }
            default -> throw new IllegalArgumentException(status);
        }
        if (status.equals("ENTREGADO") || status.equals("VENCIDO") || status.equals("DEVUELTO")) {
            row.put("delivered_at", start.atTime(9, 0));
            row.put("delivered_by", staff);
        }
        if (status.equals("DEVUELTO")) {
            row.put("returned_at", start.atTime(11, 0));
            row.put("returned_by", staff);
        }
        if (status.equals("NO_RECOGIDO")) {
            row.put("status", "RECHAZADO");
            row.put("closed_at", deadline);
            row.put("closure_reason", "NO_RECOGIDO");
        }
        long id = insert("loans", row);
        insert("loan_items", Map.of("loan_id", id, "equipment_id", equipmentId, "quantity", quantity));
        return id;
    }

    private long approved(long equipmentId, int quantity, LocalDate start, LocalDate end) {
        return loan(equipmentId, quantity, "APROBADO", start, end, at(start, 10, 0));
    }

    private long delivered(long equipmentId, int quantity, String status, LocalDate start, LocalDate end) {
        return loan(equipmentId, quantity, status, start, end, at(start, 10, 0));
    }

    private ResultActions search(String token, String q, LocalDate from, LocalDate to) throws Exception {
        return mvc.perform(as(get("/api/equipment").param("q", q).param("from", from.toString())
                .param("to", to.toString()), token));
    }

    private static MockHttpServletRequestBuilder as(MockHttpServletRequestBuilder request, String token) {
        return request.header("Authorization", "Bearer " + token);
    }

    private int available(String token, long equipmentId, String name, LocalDate from, LocalDate to) throws Exception {
        MvcResult result = search(token, name, from, to).andExpect(status().isOk()).andReturn();
        List<Integer> units = JsonPath.read(result.getResponse().getContentAsString(),
                "$.content[?(@.id==" + equipmentId + ")].availableUnits");
        assertThat(units).hasSize(1);
        return units.get(0);
    }

    // ---------------------------------------------------------------- escenarios de HU-03

    @Test
    void scenario1ReturnsTheAvailableUnitsAfterAnApprovedLoanThatOverlapsTheRange() throws Exception {
        String token = tokenOf(Role.ESTUDIANTE);
        String name = "Cámara Canon EOS R10 " + unique();
        long id = equipment(name, 3);
        approved(id, 1, day(2), day(4));

        MvcResult result = search(token, "cámara", day(3), day(5)).andExpect(status().isOk()).andReturn();

        List<Integer> units = JsonPath.read(result.getResponse().getContentAsString(),
                "$.content[?(@.id==" + id + ")].availableUnits");
        assertThat(units).containsExactly(2);
        mvc.perform(as(get("/api/equipment").param("q", name).param("from", day(3).toString())
                        .param("to", day(5).toString()), token))
                .andExpect(jsonPath("$.content[0].name").value(name))
                .andExpect(jsonPath("$.content[0].categoryName").value("Audiovisual"))
                .andExpect(jsonPath("$.content[0].status").value("DISPONIBLE"))
                .andExpect(jsonPath("$.content[0].availableUnits").value(2))
                .andExpect(jsonPath("$.totalElements").value(1));
    }

    @Test
    void scenario2ALoanEndingTheSameDayAsTheRangeStartsStillRetainsAndTheNextDayDoesNot() throws Exception {
        String token = tokenOf(Role.ESTUDIANTE);
        String name = "Proyector " + unique();
        long id = equipment(name, 3);
        approved(id, 1, day(0), day(2));

        assertThat(available(token, id, name, day(2), day(4))).isEqualTo(2);
        assertThat(available(token, id, name, day(3), day(4))).isEqualTo(3);
        assertThat(available(token, id, name, day(0), day(0))).isEqualTo(2);
    }

    @Test
    void scenario3PendingRejectedCancelledAndReturnedLoansDoNotRetain() throws Exception {
        String token = tokenOf(Role.ESTUDIANTE);
        String name = "Trípode " + unique();
        long id = equipment(name, 5);
        loan(id, 2, "SOLICITADO", day(1), day(3), null);
        loan(id, 2, "DEVUELTO", day(0), day(2), at(day(0), 10, 0));
        loan(id, 2, "NO_RECOGIDO", day(0), day(2), at(day(0), 10, 0));
        actors();
        long rejected = loan(id, 1, "SOLICITADO", day(1), day(3), null);
        jdbc.update("UPDATE loans SET status = 'RECHAZADO', closed_at = ?, closed_by = ?, "
                        + "closure_reason = 'RECHAZO_MANUAL', closure_note = 'No hay unidades suficientes' WHERE id = ?",
                at(day(0), 8, 30), staff, rejected);
        long cancelled = loan(id, 1, "SOLICITADO", day(1), day(3), null);
        jdbc.update("UPDATE loans SET status = 'CANCELADO', closed_at = ?, closed_by = ?, "
                + "closure_reason = 'CANCELACION_USUARIO' WHERE id = ?", at(day(0), 8, 30), student, cancelled);

        assertThat(available(token, id, name, day(0), day(3))).isEqualTo(5);
    }

    @Test
    void scenario4ADeliveredLoanWhoseEndDatePassedKeepsRetainingAsLongAsItIsNotReturned() throws Exception {
        String token = tokenOf(Role.ESTUDIANTE);
        String name = "Microscopio " + unique();
        long delivered = equipment(name + " A", 5);
        delivered(delivered, 2, "ENTREGADO", day(-5), day(-2));
        long overdue = equipment(name + " B", 5);
        delivered(overdue, 2, "VENCIDO", day(-5), day(-2));

        assertThat(available(token, delivered, name + " A", day(1), day(3))).isEqualTo(3);
        assertThat(available(token, overdue, name + " B", day(1), day(3))).isEqualTo(3);
        assertThat(available(token, overdue, name + " B", day(0), day(0))).isEqualTo(3);
    }

    @Test
    void aDeliveredLoanWithinItsRangeRetainsOnlyThatRange() throws Exception {
        String token = tokenOf(Role.ESTUDIANTE);
        String name = "Osciloscopio " + unique();
        long id = equipment(name, 4);
        delivered(id, 3, "ENTREGADO", day(0), day(2));

        assertThat(available(token, id, name, day(1), day(2))).isEqualTo(1);
        assertThat(available(token, id, name, day(3), day(5))).isEqualTo(4);
    }

    @Test
    void scenario4bAvailabilityIsNeverNegative() throws Exception {
        String token = tokenOf(Role.ESTUDIANTE);
        String name = "Multímetro " + unique();
        long id = equipment(name, 1);
        // El total bajo a 1 unidad (devolucion con perdidas) y los prestamos aprobados retienen 2.
        approved(id, 2, day(1), day(2));

        assertThat(available(token, id, name, day(1), day(2))).isZero();
    }

    @Test
    void scenario4cAnOneDayLoanApprovedAtFivePmRetainsTheNextDayUntilItsPickupDeadline() throws Exception {
        String token = tokenOf(Role.ESTUDIANTE);
        String name = "Laptop " + unique();
        long id = equipment(name, 1);
        // Del 10 al 10, aprobado a las 5:00 PM del 10: plazo hasta las 10:00 AM del 11.
        long loan = loan(id, 1, "APROBADO", day(0), day(0), at(day(1), 10, 0));
        jdbc.update("UPDATE loans SET approved_at = ? WHERE id = ?", at(day(0), 17, 0), loan);

        assertThat(available(token, id, name, day(1), day(1))).isZero();
        assertThat(available(token, id, name, day(0), day(0))).isZero();
        assertThat(available(token, id, name, day(2), day(2))).isEqualTo(1);
    }

    @Test
    void anApprovedLoanWithAnExpiredPickupDeadlineStopsRetainingEvenIfTheJobHasNotRunYet() throws Exception {
        String token = tokenOf(Role.ESTUDIANTE);
        String name = "Cable HDMI " + unique();
        long expired = equipment(name + " A", 2);
        // El plazo vencio ayer a las 10:00 y la fecha fin es posterior a hoy; el estado sigue APROBADO.
        loan(expired, 2, "APROBADO", day(-1), day(3), at(day(-1), 10, 0));
        long exactlyNow = equipment(name + " B", 2);
        loan(exactlyNow, 2, "APROBADO", day(0), day(3), NOW);
        long oneSecondLeft = equipment(name + " C", 2);
        loan(oneSecondLeft, 2, "APROBADO", day(0), day(0), NOW.plusSeconds(1));

        assertThat(available(token, expired, name + " A", day(1), day(2))).isEqualTo(2);
        assertThat(available(token, exactlyNow, name + " B", day(1), day(2))).isEqualTo(2);
        assertThat(available(token, oneSecondLeft, name + " C", day(0), day(0))).isZero();
    }

    @Test
    void scenario5FilteringByCategoryReturnsOnlyThatCategory() throws Exception {
        String token = tokenOf(Role.ESTUDIANTE);
        String tag = unique();
        equipment("Cámara " + tag, 2, "DISPONIBLE", "Audiovisual");
        equipment("Micrófono " + tag, 2, "DISPONIBLE", "Audiovisual");
        equipment("Servidor " + tag, 2, "DISPONIBLE", "Cómputo");

        mvc.perform(as(get("/api/equipment").param("q", tag).param("categoryId", String.valueOf(category("Audiovisual")))
                        .param("from", day(1).toString()).param("to", day(2).toString()), token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.content[*].categoryName").value(org.hamcrest.Matchers.everyItem(
                        org.hamcrest.Matchers.is("Audiovisual"))))
                .andExpect(jsonPath("$.content[*].name").value(contains("Cámara " + tag, "Micrófono " + tag)));
    }

    @Test
    void theNameSearchIsPartialAndIgnoresCaseAndAccents() throws Exception {
        String token = tokenOf(Role.ESTUDIANTE);
        String tag = unique();
        equipment("Cámara Canon " + tag, 1);

        for (String text : List.of("cámara", "CAMARA", "canon " + tag.substring(0, 5), "mara can")) {
            search(token, text, day(1), day(1)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.content[?(@.name=='Cámara Canon " + tag + "')]").exists());
        }
        search(token, "Cámara Canon " + tag + "zzz", day(1), day(1)).andExpect(jsonPath("$.totalElements").value(0));
    }

    @Test
    void scenario6AnEquipmentInMaintenanceIsShownAsNotAvailableAndARetiredOneDoesNotAppear() throws Exception {
        String token = tokenOf(Role.ESTUDIANTE);
        String tag = unique();
        long maintenance = equipment("Equipo en mantenimiento " + tag, 4, "MANTENIMIENTO", "Cómputo");
        long retired = equipment("Equipo retirado " + tag, 4, "DISPONIBLE", "Cómputo");
        jdbc.update("UPDATE equipment SET deleted_at = ? WHERE id = ?", NOW, retired);
        // Un prestamo del equipo en mantenimiento no debe consultarse ni cambiar su "0 unidades".
        approved(maintenance, 1, day(1), day(2));

        MvcResult result = search(token, tag, day(1), day(2)).andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].id").value((int) maintenance))
                .andExpect(jsonPath("$.content[0].status").value("MANTENIMIENTO"))
                .andExpect(jsonPath("$.content[0].availableUnits").value(0)).andReturn();
        assertThat(result.getResponse().getContentAsString()).doesNotContain("Equipo retirado");
    }

    @Test
    void scenario7AnEightDayRangeIsRejectedOnToAndNoSearchRuns() throws Exception {
        String token = tokenOf(Role.ESTUDIANTE);
        clearInvocations(equipmentRepository);

        search(token, null, day(0), day(7)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors", hasSize(1)))
                .andExpect(jsonPath("$.errors[0].field").value("to"))
                .andExpect(jsonPath("$.errors[0].message").value("El rango máximo es de 7 días"));

        verify(equipmentRepository, times(0)).searchActive(any(), any(), any(), any());
        search(token, null, day(0), day(6)).andExpect(status().isOk());
    }

    @Test
    void scenario8AnInvertedRangeIsRejectedOnTo() throws Exception {
        String token = tokenOf(Role.ESTUDIANTE);

        search(token, null, day(2), day(0)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors", hasSize(1)))
                .andExpect(jsonPath("$.errors[0].field").value("to"))
                .andExpect(jsonPath("$.errors[0].message")
                        .value("La fecha fin no puede ser anterior a la fecha inicio"));
    }

    @Test
    void scenario9AStartBeforeTodayIsRejectedOnFrom() throws Exception {
        String token = tokenOf(Role.ESTUDIANTE);

        search(token, null, day(-1), day(1)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors", hasSize(1)))
                .andExpect(jsonPath("$.errors[0].field").value("from"))
                .andExpect(jsonPath("$.errors[0].message").value("La fecha de inicio no puede ser anterior a hoy"));
        search(token, null, day(0), day(0)).andExpect(status().isOk());
    }

    @Test
    void theRangeIsRequiredAndMustBeAValidDate() throws Exception {
        String token = tokenOf(Role.ESTUDIANTE);

        mvc.perform(as(get("/api/equipment"), token)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors[?(@.field=='from')].message").value("Este campo es obligatorio"))
                .andExpect(jsonPath("$.errors[?(@.field=='to')].message").value("Este campo es obligatorio"));
        mvc.perform(as(get("/api/equipment").param("from", "no-es-fecha").param("to", day(1).toString()), token))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors[0].field").value("from"));
    }

    // ---------------------------------------------------------------- paginacion, orden y N+1

    @Test
    void thePageIsOrderedByNameWithTwelveByDefaultAndOneRetentionQueryPerPage() throws Exception {
        String token = tokenOf(Role.ESTUDIANTE);
        String tag = unique();
        long c = equipment("C " + tag, 2);
        long a = equipment("A " + tag, 2);
        long b = equipment("B " + tag, 2);
        approved(a, 1, day(1), day(1));
        approved(b, 2, day(1), day(1));
        approved(c, 1, day(1), day(1));
        clearInvocations(retention, equipmentRepository);

        search(token, tag, day(1), day(1)).andExpect(status().isOk())
                .andExpect(jsonPath("$.size").value(12))
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.totalPages").value(1))
                .andExpect(jsonPath("$.content[*].name").value(contains("A " + tag, "B " + tag, "C " + tag)))
                .andExpect(jsonPath("$.content[*].availableUnits").value(contains(1, 0, 1)));

        verify(retention, times(1)).retainedUnits(anyCollection(), any(), any(), any(), any());
        verify(equipmentRepository, times(1)).searchActive(any(), any(), any(), any());
        mvc.perform(as(get("/api/equipment").param("q", tag).param("from", day(1).toString())
                        .param("to", day(1).toString()).param("size", "2").param("page", "1"), token))
                .andExpect(jsonPath("$.content[*].name").value(contains("C " + tag)))
                .andExpect(jsonPath("$.totalElements").value(3)).andExpect(jsonPath("$.totalPages").value(2));
        mvc.perform(as(get("/api/equipment").param("q", tag).param("from", day(1).toString())
                        .param("to", day(1).toString()).param("sort", "name,desc"), token))
                .andExpect(jsonPath("$.content[*].name").value(contains("C " + tag, "B " + tag, "A " + tag)));
        mvc.perform(as(get("/api/equipment").param("q", tag).param("from", day(1).toString())
                        .param("to", day(1).toString()).param("sort", "totalUnits"), token))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

    // ---------------------------------------------------------------- roles

    @Test
    void theThreeRolesCanSearchButOnlyManagersReadTheInventory() throws Exception {
        String tag = unique();
        equipment("Equipo roles " + tag, 2);

        for (Role role : Role.values()) {
            String token = tokenOf(role);
            search(token, tag, day(1), day(1)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.totalElements").value(1))
                    .andExpect(jsonPath("$.content[0].totalUnits").doesNotExist())
                    .andExpect(jsonPath("$.content[0].committedUnits").doesNotExist())
                    .andExpect(jsonPath("$.content[0].version").doesNotExist());
            int inventory = mvc.perform(as(get("/api/equipment/inventory"), token)).andReturn().getResponse()
                    .getStatus();
            assertThat(inventory).isEqualTo(role == Role.ESTUDIANTE ? 403 : 200);
        }
    }

    @Test
    void searchWithoutASessionIsUnauthenticated() throws Exception {
        mvc.perform(get("/api/equipment").param("from", day(1).toString()).param("to", day(1).toString()))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
    }

    // ---------------------------------------------------------------- coherencia dominio y SQL

    @Test
    void theSqlRetentionMatchesTheDomainRangeForEveryStatusAndDateCombination() {
        record Case(long equipmentId, int quantity, LoanStatus status, LocalDate start, LocalDate end,
                LocalDateTime deadline) {}
        List<Case> cases = new ArrayList<>();
        int n = 0;
        for (int startOffset = -3; startOffset <= 3; startOffset++) {
            for (int length = 0; length <= 2; length++) {
                LocalDate start = day(startOffset);
                LocalDate end = start.plusDays(length);
                for (String status : List.of("APROBADO", "APROBADO_TARDE", "ENTREGADO", "VENCIDO", "DEVUELTO",
                        "SOLICITADO")) {
                    int quantity = 1 + (n++ % 3);
                    long equipmentId = equipment("Rejilla " + unique(), 9);
                    String dbStatus = status.startsWith("APROBADO") ? "APROBADO" : status;
                    // APROBADO_TARDE: el plazo cae un dia despues de la fecha fin (plazo mas largo que el rango).
                    LocalDateTime deadline = status.equals("APROBADO_TARDE") ? at(end.plusDays(1), 10, 0)
                            : at(start, 10, 0);
                    if (dbStatus.equals("SOLICITADO")) {
                        deadline = null;
                    }
                    loan(equipmentId, quantity, dbStatus, start, end, deadline);
                    cases.add(new Case(equipmentId, quantity, LoanStatus.valueOf(dbStatus), start, end, deadline));
                }
            }
        }
        List<Long> ids = cases.stream().map(Case::equipmentId).toList();
        int compared = 0;
        for (int fromOffset = 0; fromOffset <= 6; fromOffset++) {
            for (int toOffset = fromOffset; toOffset <= fromOffset + 6; toOffset++) {
                LocalDate from = day(fromOffset);
                LocalDate to = day(toOffset);
                Map<Long, Integer> sql = usage.retainedUnits(ids, from, to);
                for (Case c : cases) {
                    boolean domain = RetentionRange.of(c.status(), c.start(), c.end(), c.deadline(), NOW)
                            .map(range -> range.overlaps(from, to)).orElse(false);
                    assertThat(sql.get(c.equipmentId())).as("%s %s-%s consulta %s-%s", c.status(), c.start(), c.end(),
                            from, to).isEqualTo(domain ? c.quantity() : 0);
                    compared++;
                }
            }
        }
        assertThat(compared).isGreaterThan(4000);
    }

    // ---------------------------------------------------------------- unidades comprometidas reales (HU-02a, escenario 4)

    private MvcResult send(MockHttpServletRequestBuilder request, String token, Object payload) throws Exception {
        return mvc.perform(as(request, token).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(payload))).andReturn();
    }

    private Map<String, Object> editBody(String code, String name, int units, long version) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("inventoryCode", code);
        body.put("name", name);
        body.put("categoryId", category("Audiovisual"));
        body.put("totalUnits", units);
        body.put("status", "DISPONIBLE");
        body.put("version", version);
        return body;
    }

    @Test
    void committedUnitsAreThePeakOfDailyRetentionAndBlockReducingTheTotalBelowThem() throws Exception {
        String token = tokenOf(Role.ENCARGADO);
        String name = "Equipo comprometido " + unique();
        long id = equipment(name, 5);
        String code = jdbc.queryForObject("SELECT inventory_code FROM equipment WHERE id = ?", String.class, id);
        approved(id, 3, day(2), day(4));
        approved(id, 2, day(8), day(9));
        delivered(id, 1, "ENTREGADO", day(-4), day(-2));

        // Pico: dia 2 a 4 = 3 + 1 (el ENTREGADO atrasado retiene cada dia desde hoy) = 4; dia 8 a 9 = 2 + 1 = 3.
        mvc.perform(as(get("/api/equipment/" + id), token)).andExpect(status().isOk())
                .andExpect(jsonPath("$.committedUnits").value(4));
        mvc.perform(as(get("/api/equipment/inventory").param("q", name), token)).andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].committedUnits").value(4));

        MvcResult tooLow = send(put("/api/equipment/" + id), token, editBody(code, name, 3, 0));
        assertThat(tooLow.getResponse().getStatus()).isEqualTo(409);
        assertThat((String) JsonPath.read(tooLow.getResponse().getContentAsString(), "$.code"))
                .isEqualTo("COMMITTED_UNITS");
        assertThat((String) JsonPath.read(tooLow.getResponse().getContentAsString(), "$.detail"))
                .isEqualTo("Hay 4 unidades comprometidas");
        MvcResult exactly = send(put("/api/equipment/" + id), token, editBody(code, name, 4, 0));
        assertThat(exactly.getResponse().getStatus()).isEqualTo(200);
    }

    /**
     * HU-02a, escenario 4 tal como lo escribe la historia (A-5 del plan, PLAB-59), con un APROBADO real en MySQL y el
     * servicio real de {@code loans} (sin simulacros): hoy es 1 de noviembre (aqui hoy), un equipo de 5 unidades con un
     * APROBADO de 3 unidades del 10 al 12 (hoy + 9 a hoy + 11) y se edita el total a 2.
     */
    @Test
    void hu02aScenario4RejectsReducingTheTotalBelowTheUnitsOfARealApprovedLoan() throws Exception {
        String token = tokenOf(Role.ENCARGADO);
        String name = "Equipo escenario 4 " + unique();
        long id = equipment(name, 5);
        String code = jdbc.queryForObject("SELECT inventory_code FROM equipment WHERE id = ?", String.class, id);
        approved(id, 3, day(9), day(11));

        mvc.perform(as(get("/api/equipment/" + id), token)).andExpect(status().isOk())
                .andExpect(jsonPath("$.committedUnits").value(3));
        MvcResult rejected = send(put("/api/equipment/" + id), token, editBody(code, name, 2, 0));

        assertThat(rejected.getResponse().getStatus()).isEqualTo(409);
        assertThat((String) JsonPath.read(rejected.getResponse().getContentAsString(), "$.code"))
                .isEqualTo("COMMITTED_UNITS");
        assertThat((String) JsonPath.read(rejected.getResponse().getContentAsString(), "$.detail"))
                .isEqualTo("Hay 3 unidades comprometidas");
        assertThat(jdbc.queryForObject("SELECT total_units FROM equipment WHERE id = ?", Integer.class, id))
                .as("el rechazo no modifica el equipo").isEqualTo(5);
        assertThat(jdbc.queryForObject("SELECT version FROM equipment WHERE id = ?", Integer.class, id)).isZero();
        // El limite exacto: igual a lo comprometido si se admite.
        MvcResult exactly = send(put("/api/equipment/" + id), token, editBody(code, name, 3, 0));
        assertThat(exactly.getResponse().getStatus()).isEqualTo(200);
        assertThat((Integer) JsonPath.read(exactly.getResponse().getContentAsString(), "$.totalUnits")).isEqualTo(3);
    }

    @Test
    void theUnitsOfAnApprovedLoanStopBlockingTheReductionWhenTheStudentCancelsIt() throws Exception {
        String token = tokenOf(Role.ADMIN);
        String name = "Equipo cancelado " + unique();
        long id = equipment(name, 5);
        String code = jdbc.queryForObject("SELECT inventory_code FROM equipment WHERE id = ?", String.class, id);
        long loanId = approved(id, 3, day(9), day(11));
        assertThat(send(put("/api/equipment/" + id), token, editBody(code, name, 2, 0)).getResponse().getStatus())
                .isEqualTo(409);

        // SH-07: APROBADO -> CANCELADO antes de la entrega; ya no retiene ni compromete unidades.
        jdbc.update("UPDATE loans SET status = 'CANCELADO', closed_at = ?, closed_by = ?, "
                + "closure_reason = 'CANCELACION_USUARIO' WHERE id = ?", at(day(8), 12, 0), student, loanId);

        mvc.perform(as(get("/api/equipment/" + id), token)).andExpect(jsonPath("$.committedUnits").value(0));
        MvcResult reduced = send(put("/api/equipment/" + id), token, editBody(code, name, 2, 0));
        assertThat(reduced.getResponse().getStatus()).isEqualTo(200);
        assertThat((Integer) JsonPath.read(reduced.getResponse().getContentAsString(), "$.totalUnits")).isEqualTo(2);
    }

    @Test
    void anOverdueDeliveredLoanCommitsItsUnitsEveryDayFromTodayAndBlocksTheReduction() throws Exception {
        String token = tokenOf(Role.ENCARGADO);
        String name = "Equipo vencido " + unique();
        long id = equipment(name, 4);
        String code = jdbc.queryForObject("SELECT inventory_code FROM equipment WHERE id = ?", String.class, id);
        delivered(id, 2, "VENCIDO", day(-6), day(-3));
        approved(id, 1, day(20), day(21));

        // Pico: el VENCIDO retiene 2 cada dia desde hoy; el 20 y el 21 se suma el APROBADO (2 + 1).
        mvc.perform(as(get("/api/equipment/" + id), token)).andExpect(jsonPath("$.committedUnits").value(3));
        MvcResult rejected = send(put("/api/equipment/" + id), token, editBody(code, name, 2, 0));
        assertThat(rejected.getResponse().getStatus()).isEqualTo(409);
        assertThat((String) JsonPath.read(rejected.getResponse().getContentAsString(), "$.detail"))
                .isEqualTo("Hay 3 unidades comprometidas");
    }

    @Test
    void committedUnitsIgnoreRequestedReturnedAndExpiredLoans() throws Exception {
        String token = tokenOf(Role.ADMIN);
        String name = "Equipo sin compromisos " + unique();
        long id = equipment(name, 5);
        loan(id, 2, "SOLICITADO", day(1), day(2), null);
        loan(id, 2, "DEVUELTO", day(-1), day(1), at(day(-1), 10, 0));
        loan(id, 2, "APROBADO", day(-2), day(3), at(day(-2), 10, 0));

        mvc.perform(as(get("/api/equipment/" + id), token)).andExpect(status().isOk())
                .andExpect(jsonPath("$.committedUnits").value(0));
        assertThat(usage.committedUnits(id)).isZero();
        assertThat(usage.committedUnits(List.of(id, Long.MAX_VALUE))).containsEntry(id, 0)
                .containsEntry(Long.MAX_VALUE, 0);
    }

    @Test
    void theRetentionUsesTheClockOfTheApplicationNotTheOneOfMySql() throws Exception {
        String name = "Reloj " + unique();
        long id = equipment(name, 2);
        approved(id, 2, day(0), day(0));
        try {
            clock.set(at(day(0), 9, 59).atZone(BOGOTA).toInstant());
            String token = tokenOf(Role.ESTUDIANTE);

            assertThat(available(token, id, name, day(0), day(0))).isZero();
            clock.advance(java.time.Duration.ofMinutes(1)); // 10:00:00 = el plazo de recogida: ya no retiene (A-12)
            assertThat(available(token, id, name, day(0), day(0))).isEqualTo(2);
        } finally {
            clock.set(NOW.atZone(BOGOTA).toInstant());
        }
    }
}
