package co.prestalab.loans;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import co.prestalab.auth.entity.User;
import co.prestalab.auth.repository.UserRepository;
import co.prestalab.shared.security.Role;
import co.prestalab.support.AbstractMySqlIT;
import co.prestalab.support.MutableClock;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jayway.jsonpath.JsonPath;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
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
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * Base de las pruebas de integracion de PLAB-60 (HU-04): contexto completo con MySQL 8 real y reloj fijo (hoy es el 10 de
 * junio de 2031 a las 09:00 en Bogota). Cada prueba crea sus estudiantes y equipos con datos unicos; nunca se borra nada.
 * Los prestamos "ya existentes" se insertan por SQL en el estado que haga falta, con las fechas coherentes con los CHECK.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles({"dev", "it-support"})
@Import(AbstractLoanIT.TestClockConfig.class)
public abstract class AbstractLoanIT extends AbstractMySqlIT {

    protected static final String PASSWORD = "Clave2024";
    protected static final ZoneId BOGOTA = ZoneId.of("America/Bogota");
    protected static final LocalDate TODAY = LocalDate.of(2031, 6, 10);
    protected static final LocalDateTime NOW = TODAY.atTime(9, 0);

    @TestConfiguration
    static class TestClockConfig {
        @Bean
        @Primary
        MutableClock testClock() {
            return new MutableClock(NOW.atZone(BOGOTA).toInstant(), BOGOTA);
        }
    }

    /** Una cuenta con su access token. */
    protected record Account(long id, String token) {}

    @Autowired
    protected MockMvc mvc;
    @Autowired
    protected JdbcTemplate jdbc;
    @Autowired
    protected UserRepository users;
    @Autowired
    protected PasswordEncoder passwordEncoder;
    @Autowired
    protected ObjectMapper json;

    protected static LocalDate day(int offset) {
        return TODAY.plusDays(offset);
    }

    protected static String unique() {
        return UUID.randomUUID().toString().replace("-", "").substring(0, 10);
    }

    protected Account account(Role role) throws Exception {
        String email = "u" + UUID.randomUUID().toString().replace("-", "") + "@institucion.edu";
        User saved = users.saveAndFlush(User.provision("Cuenta " + role, email, passwordEncoder.encode(PASSWORD), role));
        MvcResult login = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("email", email, "password", PASSWORD)))).andReturn();
        assertThat(login.getResponse().getStatus()).as(login.getResponse().getContentAsString()).isEqualTo(200);
        return new Account(saved.getId(), JsonPath.read(login.getResponse().getContentAsString(), "$.accessToken"));
    }

    protected Account student() throws Exception {
        return account(Role.ESTUDIANTE);
    }

    protected static MockHttpServletRequestBuilder as(MockHttpServletRequestBuilder request, Account account) {
        return request.header("Authorization", "Bearer " + account.token());
    }

    protected long category(String name) {
        return jdbc.queryForObject("SELECT id FROM categories WHERE name = ?", Long.class, name);
    }

    protected long equipment(String name, int units, String status) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("inventory_code", "LN-" + unique());
        row.put("name", name);
        row.put("category_id", category("Audiovisual"));
        row.put("total_units", units);
        row.put("status", status);
        return insert("equipment", row);
    }

    protected long equipment(String name, int units) {
        return equipment(name, units, "DISPONIBLE");
    }

    protected long insert(String table, Map<String, Object> values) {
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

    /** Un encargado real para las columnas *_by de los prestamos insertados por SQL. */
    protected long staffId() {
        return insert("users", Map.of("full_name", "Encargado " + unique(), "email",
                "st" + unique() + "@institucion.edu", "password_hash", "x", "role", "ENCARGADO"));
    }

    /**
     * Inserta un prestamo del estudiante con un item en el estado dado. {@code status} admite los de la tabla mas
     * {@code NO_RECOGIDO}. {@code deadline} es el plazo de recogida de los que fueron aprobados.
     */
    protected long loan(long studentId, long equipmentId, int quantity, String status, LocalDate start, LocalDate end,
            LocalDateTime deadline) {
        long staff = staffId();
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("student_id", studentId);
        row.put("status", status);
        row.put("start_date", start);
        row.put("end_date", end);
        // Mismo instante que el reloj de la aplicacion: el orden por fecha de creacion debe ser el de la creacion.
        row.put("created_at", NOW.minusMinutes(1));
        switch (status) {
            case "SOLICITADO", "RECHAZADO_MANUAL", "CANCELADO" -> { }
            case "APROBADO", "ENTREGADO", "VENCIDO", "DEVUELTO", "NO_RECOGIDO" -> {
                row.put("approved_at", start.atTime(8, 0));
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
        if (status.equals("RECHAZADO_MANUAL")) {
            row.put("status", "RECHAZADO");
            row.put("closed_at", start.atTime(8, 30));
            row.put("closed_by", staff);
            row.put("closure_reason", "RECHAZO_MANUAL");
            row.put("closure_note", "Equipo reservado para examen");
        }
        if (status.equals("CANCELADO")) {
            row.put("closed_at", start.atTime(8, 30));
            row.put("closed_by", studentId);
            row.put("closure_reason", "CANCELACION_USUARIO");
        }
        long id = insert("loans", row);
        insert("loan_items", Map.of("loan_id", id, "equipment_id", equipmentId, "quantity", quantity));
        return id;
    }

    /** Un prestamo en curso (SOLICITADO con inicio futuro) para llenar el cupo del estudiante. */
    protected long pending(long studentId, long equipmentId) {
        return loan(studentId, equipmentId, 1, "SOLICITADO", day(20), day(21), null);
    }

    protected long approved(long studentId, long equipmentId, int quantity, LocalDate start, LocalDate end) {
        return loan(studentId, equipmentId, quantity, "APROBADO", start, end, start.atTime(10, 0));
    }

    protected long inProgressCount(long studentId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM loans WHERE student_id = ? AND status IN "
                + "('SOLICITADO','APROBADO','ENTREGADO','VENCIDO')", Long.class, studentId);
    }

    protected long loanCount(long studentId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM loans WHERE student_id = ?", Long.class, studentId);
    }

    protected String body(LocalDate start, LocalDate end, long equipmentId, int quantity) {
        return "{\"startDate\":\"" + start + "\",\"endDate\":\"" + end + "\",\"items\":[{\"equipmentId\":" + equipmentId
                + ",\"quantity\":" + quantity + "}]}";
    }
}
