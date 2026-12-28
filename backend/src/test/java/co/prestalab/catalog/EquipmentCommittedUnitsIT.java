package co.prestalab.catalog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import co.prestalab.auth.entity.User;
import co.prestalab.auth.repository.UserRepository;
import co.prestalab.catalog.api.EquipmentUsageService;
import co.prestalab.shared.security.Role;
import co.prestalab.support.AbstractMySqlIT;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jayway.jsonpath.JsonPath;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * HU-02a, escenario 4 por HTTP con un {@link EquipmentUsageService} simulado que informa 3 unidades comprometidas
 * (A-5 del plan: el escenario con prestamos reales pasa a PLAB-59 cuando PLAB-57 implemente el calculo).
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles({"dev", "it-support"})
class EquipmentCommittedUnitsIT extends AbstractMySqlIT {

    private static final String PASSWORD = "Clave2024";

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
    @MockitoBean
    private EquipmentUsageService usage;

    private String tokenOf(Role role) throws Exception {
        String email = "u" + UUID.randomUUID().toString().replace("-", "") + "@institucion.edu";
        users.saveAndFlush(User.provision("Cuenta " + role, email, passwordEncoder.encode(PASSWORD), role));
        MvcResult login = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("email", email, "password", PASSWORD)))).andReturn();
        return JsonPath.read(login.getResponse().getContentAsString(), "$.accessToken");
    }

    private MvcResult send(MockHttpServletRequestBuilder request, String token, Object payload) throws Exception {
        return mvc.perform(request.header("Authorization", "Bearer " + token).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(payload))).andReturn();
    }

    private Map<String, Object> body(String code, int units, Integer version) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("inventoryCode", code);
        body.put("name", "Equipo " + code);
        body.put("categoryId", jdbc.queryForObject("SELECT id FROM categories WHERE name = 'Cómputo'", Long.class));
        body.put("totalUnits", units);
        body.put("status", "DISPONIBLE");
        if (version != null) {
            body.put("version", version);
        }
        return body;
    }

    @Test
    void reducingTheUnitsBelowTheCommittedOnesIsRejectedWithTheMessageOfTheStory() throws Exception {
        String token = tokenOf(Role.ENCARGADO);
        String code = "CMT-" + UUID.randomUUID().toString().substring(0, 8);
        MvcResult created = send(post("/api/equipment"), token, body(code, 5, null));
        long id = ((Number) JsonPath.read(created.getResponse().getContentAsString(), "$.id")).longValue();
        when(usage.committedUnits(id)).thenReturn(3);

        MvcResult tooLow = send(put("/api/equipment/" + id), token, body(code, 2, 0));
        MvcResult exactly = send(put("/api/equipment/" + id), token, body(code, 3, 0));

        assertThat(tooLow.getResponse().getStatus()).isEqualTo(409);
        assertThat((String) JsonPath.read(tooLow.getResponse().getContentAsString(), "$.code"))
                .isEqualTo("COMMITTED_UNITS");
        assertThat((String) JsonPath.read(tooLow.getResponse().getContentAsString(), "$.detail"))
                .isEqualTo("Hay 3 unidades comprometidas");
        assertThat(exactly.getResponse().getStatus()).isEqualTo(200);
        assertThat((Integer) JsonPath.read(exactly.getResponse().getContentAsString(), "$.committedUnits"))
                .isEqualTo(3);
    }

    @Test
    void detailAndInventoryShowTheCommittedUnitsOfLoans() throws Exception {
        String token = tokenOf(Role.ADMIN);
        String code = "CMI-" + UUID.randomUUID().toString().substring(0, 8);
        MvcResult created = send(post("/api/equipment"), token, body(code, 5, null));
        long id = ((Number) JsonPath.read(created.getResponse().getContentAsString(), "$.id")).longValue();
        when(usage.committedUnits(id)).thenReturn(4);
        when(usage.committedUnits(anyCollection())).thenAnswer(call -> ((java.util.Collection<Long>) call.getArgument(0))
                .stream().collect(Collectors.toMap(x -> x, x -> x == id ? 4 : 0)));

        mvc.perform(get("/api/equipment/" + id).header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.committedUnits").value(4));
        mvc.perform(get("/api/equipment/inventory").param("q", code).header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.content[0].committedUnits").value(4));
    }
}
