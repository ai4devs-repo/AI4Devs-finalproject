package co.prestalab.catalog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import co.prestalab.auth.entity.User;
import co.prestalab.auth.repository.UserRepository;
import co.prestalab.catalog.repository.CategoryRepository;
import co.prestalab.shared.security.Role;
import co.prestalab.support.AbstractMySqlIT;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jayway.jsonpath.JsonPath;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * PLAB-53 (HU-02a): categorias con cache, alta, edicion, detalle e inventario sobre el contexto completo con MySQL 8
 * real, por rol y por criterio de aceptacion. Cada prueba crea sus cuentas y sus equipos (codigo y nombre unicos); nunca
 * se borra nada. {@code EquipmentUsageService} es el de {@code loans} (0 comprometidas hasta PLAB-57); el escenario 4
 * con unidades comprometidas esta en {@link EquipmentCommittedUnitsIT}.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles({"dev", "it-support"})
class EquipmentCatalogIT extends AbstractMySqlIT {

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
    @MockitoSpyBean
    private CategoryRepository categoryRepository;

    // ---------------------------------------------------------------- ayudas

    private String tokenOf(Role role) throws Exception {
        String email = "u" + UUID.randomUUID().toString().replace("-", "") + "@institucion.edu";
        users.saveAndFlush(User.provision("Cuenta " + role, email, passwordEncoder.encode(PASSWORD), role));
        MvcResult login = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("email", email, "password", PASSWORD)))).andReturn();
        assertThat(login.getResponse().getStatus()).isEqualTo(200);
        return JsonPath.read(login.getResponse().getContentAsString(), "$.accessToken");
    }

    private static MockHttpServletRequestBuilder as(MockHttpServletRequestBuilder request, String token) {
        return request.header("Authorization", "Bearer " + token);
    }

    private long categoryId(String name) {
        return jdbc.queryForObject("SELECT id FROM categories WHERE name = ?", Long.class, name);
    }

    private static String unique() {
        return UUID.randomUUID().toString().replace("-", "").substring(0, 10);
    }

    private Map<String, Object> body(String code, String name, int units) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("inventoryCode", code);
        body.put("name", name);
        body.put("description", "Equipo de prueba");
        body.put("categoryId", categoryId("Cómputo"));
        body.put("totalUnits", units);
        body.put("status", "DISPONIBLE");
        return body;
    }

    private MvcResult send(MockHttpServletRequestBuilder request, String token, Object payload) throws Exception {
        return mvc.perform(as(request, token).contentType(MediaType.APPLICATION_JSON)
                .content(payload instanceof String text ? text : json.writeValueAsString(payload))).andReturn();
    }

    private long create(String token, String code, String name, int units) throws Exception {
        MvcResult result = send(post("/api/equipment"), token, body(code, name, units));
        assertThat(result.getResponse().getStatus()).as(result.getResponse().getContentAsString()).isEqualTo(201);
        return ((Number) JsonPath.read(result.getResponse().getContentAsString(), "$.id")).longValue();
    }

    private static String code(MvcResult result) throws Exception {
        return JsonPath.read(result.getResponse().getContentAsString(), "$.code");
    }

    // ---------------------------------------------------------------- categorias

    @Test
    void everyAuthenticatedRoleListsTheSeededCategoriesByNameWithAClientCache() throws Exception {
        for (Role role : Role.values()) {
            mvc.perform(as(get("/api/categories"), tokenOf(role)))
                    .andExpect(status().isOk())
                    .andExpect(header().string("Cache-Control", "max-age=300, private"))
                    .andExpect(jsonPath("$[*].name").value(org.hamcrest.Matchers.hasItems("Audiovisual", "Cómputo",
                            "Laboratorio")))
                    .andExpect(jsonPath("$[0].id").isNumber())
                    .andExpect(jsonPath("$[0].description").doesNotExist());
        }
    }

    @Test
    void theCategoriesAreOrderedByName() throws Exception {
        String token = tokenOf(Role.ESTUDIANTE);

        MvcResult result = mvc.perform(as(get("/api/categories"), token)).andExpect(status().isOk()).andReturn();

        List<String> names = JsonPath.read(result.getResponse().getContentAsString(), "$[*].name");
        assertThat(names).isSortedAccordingTo(java.text.Collator.getInstance(java.util.Locale.forLanguageTag("es")));
    }

    @Test
    void theCategoriesRequireAuthentication() throws Exception {
        mvc.perform(get("/api/categories")).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
    }

    @Test
    void theCategoriesAreReadFromTheDatabaseOnlyOnceAcrossRequests() throws Exception {
        String token = tokenOf(Role.ENCARGADO);
        mvc.perform(as(get("/api/categories"), token)).andExpect(status().isOk());
        clearInvocations(categoryRepository);

        mvc.perform(as(get("/api/categories"), token)).andExpect(status().isOk());
        mvc.perform(as(get("/api/categories"), tokenOf(Role.ESTUDIANTE))).andExpect(status().isOk());

        verify(categoryRepository, times(0)).findAllByDeletedAtIsNullOrderByNameAsc();
    }

    @Test
    void thereIsNoEndpointToManageCategories() throws Exception {
        String token = tokenOf(Role.ADMIN);

        mvc.perform(as(post("/api/categories"), token).contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Nueva\"}")).andExpect(status().isMethodNotAllowed());
        mvc.perform(as(put("/api/categories/1"), token).contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Nueva\"}")).andExpect(status().is4xxClientError());
        mvc.perform(as(delete("/api/categories/1"), token)).andExpect(status().is4xxClientError());
    }

    // ---------------------------------------------------------------- escenario 1: crear

    @Test
    void anEncargadoCreatesAnEquipmentAndItAppearsInTheInventoryWithItsUnits() throws Exception {
        String token = tokenOf(Role.ENCARGADO);
        String suffix = unique();

        MvcResult created = send(post("/api/equipment"), token,
                body("  LAB-" + suffix + " ", "Portátil Lenovo " + suffix, 5));

        assertThat(created.getResponse().getStatus()).isEqualTo(201);
        long id = ((Number) JsonPath.read(created.getResponse().getContentAsString(), "$.id")).longValue();
        assertThat(created.getResponse().getHeader("Location")).isEqualTo("/api/equipment/" + id);
        mvc.perform(as(get("/api/equipment/" + id), token))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("no-store")))
                .andExpect(jsonPath("$.inventoryCode").value("LAB-" + suffix))
                .andExpect(jsonPath("$.name").value("Portátil Lenovo " + suffix))
                .andExpect(jsonPath("$.categoryName").value("Cómputo"))
                .andExpect(jsonPath("$.totalUnits").value(5))
                .andExpect(jsonPath("$.committedUnits").value(0))
                .andExpect(jsonPath("$.status").value("DISPONIBLE"))
                .andExpect(jsonPath("$.version").value(0))
                .andExpect(jsonPath("$.createdAt").value(org.hamcrest.Matchers.endsWith("-05:00")));
        mvc.perform(as(get("/api/equipment/inventory").param("q", suffix), token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(1)))
                .andExpect(jsonPath("$.content[0].id").value(id))
                .andExpect(jsonPath("$.content[0].totalUnits").value(5));
    }

    @Test
    void anAdminCanAlsoCreateAnEquipment() throws Exception {
        create(tokenOf(Role.ADMIN), "ADM-" + unique(), "Equipo del admin " + unique(), 1);
    }

    // ---------------------------------------------------------------- escenario 2: codigo duplicado

    @Test
    void aDuplicateCodeIsRejectedWithItsMessageAlsoIgnoringCase() throws Exception {
        String token = tokenOf(Role.ENCARGADO);
        String suffix = unique();
        create(token, "DUP-" + suffix, "Equipo " + suffix, 2);

        for (String repeated : List.of("DUP-" + suffix, "dup-" + suffix, " DUP-" + suffix + " ")) {
            MvcResult result = send(post("/api/equipment"), token, body(repeated, "Otro " + suffix, 3));
            assertThat(result.getResponse().getStatus()).as(repeated).isEqualTo(409);
            assertThat(code(result)).isEqualTo("INVENTORY_CODE_EXISTS");
            assertThat((String) JsonPath.read(result.getResponse().getContentAsString(), "$.detail"))
                    .isEqualTo("El código de inventario ya existe");
        }
    }

    @Test
    void theCodeOfARetiredEquipmentStaysTaken() throws Exception {
        String token = tokenOf(Role.ENCARGADO);
        String suffix = unique();
        long id = create(token, "RET-" + suffix, "Equipo " + suffix, 2);
        jdbc.update("UPDATE equipment SET deleted_at = ? WHERE id = ?", LocalDateTime.now(), id);

        MvcResult result = send(post("/api/equipment"), token, body("RET-" + suffix, "Nuevo " + suffix, 2));

        assertThat(result.getResponse().getStatus()).isEqualTo(409);
        assertThat(code(result)).isEqualTo("INVENTORY_CODE_EXISTS");
    }

    @Test
    void twoSimultaneousCreationsWithTheSameCodeGiveOneCreatedAndOneConflictNeverAServerError() throws Exception {
        String token = tokenOf(Role.ENCARGADO);
        String suffix = unique();
        int callers = 6;
        ExecutorService pool = Executors.newFixedThreadPool(callers);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<MvcResult>> results = new ArrayList<>();
        for (int i = 0; i < callers; i++) {
            int n = i;
            results.add(pool.submit(() -> {
                start.await();
                return send(post("/api/equipment"), token, body("RACE-" + suffix, "Carrera " + suffix + n, 2));
            }));
        }
        start.countDown();
        List<Integer> statuses = new ArrayList<>();
        for (Future<MvcResult> result : results) {
            MvcResult done = result.get();
            statuses.add(done.getResponse().getStatus());
            if (done.getResponse().getStatus() == 409) {
                assertThat(code(done)).isEqualTo("INVENTORY_CODE_EXISTS");
            }
        }
        pool.shutdown();

        assertThat(statuses).containsOnly(201, 409);
        assertThat(statuses.stream().filter(s -> s == 201).count()).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM equipment WHERE inventory_code = ?", Integer.class,
                "RACE-" + suffix)).isEqualTo(1);
    }

    // ---------------------------------------------------------------- escenario 3: unidades

    @Test
    void zeroUnitsAreRejectedWithTheMessageOfTheStory() throws Exception {
        MvcResult result = send(post("/api/equipment"), tokenOf(Role.ENCARGADO), body("U-" + unique(), "Sin unidades", 0));

        assertThat(result.getResponse().getStatus()).isEqualTo(400);
        assertThat(code(result)).isEqualTo("VALIDATION_ERROR");
        assertThat((String) JsonPath.read(result.getResponse().getContentAsString(), "$.errors[0].field"))
                .isEqualTo("totalUnits");
        assertThat((String) JsonPath.read(result.getResponse().getContentAsString(), "$.errors[0].message"))
                .isEqualTo("Las unidades deben ser al menos 1");
    }

    @Test
    void invalidBodiesAreAlwaysA400AndNeverAServerError() throws Exception {
        String token = tokenOf(Role.ENCARGADO);
        Map<String, Object> noCategory = body("V-" + unique(), "Sin categoría", 1);
        noCategory.put("categoryId", 999_999);
        Map<String, Object> blank = body("   ", "   ", 1);
        Map<String, Object> negative = body("V-" + unique(), "Negativo", -4);
        Map<String, Object> tooLong = body("X".repeat(31), "N".repeat(121), 1);
        Map<String, Object> noStatus = body("V-" + unique(), "Sin estado", 1);
        noStatus.remove("status");
        Map<String, Object> badStatus = body("V-" + unique(), "Estado raro", 1);
        badStatus.put("status", "DADO_DE_BAJA");
        Map<String, Object> nullUnits = body("V-" + unique(), "Sin unidades", 1);
        nullUnits.remove("totalUnits");

        for (Map<String, Object> invalid : List.of(noCategory, blank, negative, tooLong, noStatus, nullUnits)) {
            MvcResult result = send(post("/api/equipment"), token, invalid);
            assertThat(result.getResponse().getStatus()).as(invalid.toString()).isEqualTo(400);
            assertThat(code(result)).isEqualTo("VALIDATION_ERROR");
        }
        MvcResult unknownCategory = send(post("/api/equipment"), token, noCategory);
        assertThat((String) JsonPath.read(unknownCategory.getResponse().getContentAsString(), "$.errors[0].field"))
                .isEqualTo("categoryId");
        for (Object malformed : List.of(badStatus, "{no es json", "[]", "{\"totalUnits\":\"cinco\"}")) {
            MvcResult result = send(post("/api/equipment"), token, malformed);
            assertThat(result.getResponse().getStatus()).as(String.valueOf(malformed)).isEqualTo(400);
            assertThat(code(result)).isEqualTo("MALFORMED_REQUEST");
        }
    }

    // ---------------------------------------------------------------- escenario 5: mantenimiento

    @Test
    void anEquipmentCanBeCreatedAndEditedIntoMaintenance() throws Exception {
        String token = tokenOf(Role.ENCARGADO);
        String suffix = unique();
        long id = create(token, "MNT-" + suffix, "Equipo " + suffix, 2);
        Map<String, Object> edit = body("MNT-" + suffix, "Equipo " + suffix, 2);
        edit.put("status", "MANTENIMIENTO");
        edit.put("version", 0);

        MvcResult result = send(put("/api/equipment/" + id), token, edit);

        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        assertThat((String) JsonPath.read(result.getResponse().getContentAsString(), "$.status"))
                .isEqualTo("MANTENIMIENTO");
        mvc.perform(as(get("/api/equipment/inventory").param("q", suffix).param("status", "MANTENIMIENTO"), token))
                .andExpect(jsonPath("$.content", hasSize(1)));
        mvc.perform(as(get("/api/equipment/inventory").param("q", suffix).param("status", "DISPONIBLE"), token))
                .andExpect(jsonPath("$.content", hasSize(0)));
    }

    // ---------------------------------------------------------------- escenario 6: permisos

    @Test
    void aStudentCannotManageTheCatalog() throws Exception {
        String student = tokenOf(Role.ESTUDIANTE);
        long id = create(tokenOf(Role.ENCARGADO), "PER-" + unique(), "Permisos " + unique(), 2);
        Map<String, Object> edit = body("PER-X" + unique(), "Editado", 2);
        edit.put("version", 0);

        List<MvcResult> attempts = List.of(
                send(post("/api/equipment"), student, body("PER-" + unique(), "Nuevo", 2)),
                send(put("/api/equipment/" + id), student, edit),
                mvc.perform(as(get("/api/equipment/" + id), student)).andReturn(),
                mvc.perform(as(get("/api/equipment/inventory"), student)).andReturn());

        for (MvcResult attempt : attempts) {
            assertThat(attempt.getResponse().getStatus()).isEqualTo(403);
            assertThat(code(attempt)).isEqualTo("ACCESS_DENIED");
            assertThat((String) JsonPath.read(attempt.getResponse().getContentAsString(), "$.detail"))
                    .isEqualTo("Acceso denegado");
        }
    }

    @Test
    void theManagementEndpointsRequireAuthentication() throws Exception {
        mvc.perform(post("/api/equipment").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/equipment/inventory")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/equipment/1")).andExpect(status().isUnauthorized());
        mvc.perform(put("/api/equipment/1").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
    }

    // ---------------------------------------------------------------- edicion

    @Test
    void editingChangesTheDataAndBumpsTheVersion() throws Exception {
        String token = tokenOf(Role.ENCARGADO);
        String suffix = unique();
        long id = create(token, "EDT-" + suffix, "Original " + suffix, 5);
        Map<String, Object> edit = body("EDT-" + suffix, "Editado " + suffix, 8);
        edit.put("categoryId", categoryId("Audiovisual"));
        edit.put("description", null);
        edit.put("version", 0);

        MvcResult result = send(put("/api/equipment/" + id), token, edit);

        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        String text = result.getResponse().getContentAsString();
        assertThat((String) JsonPath.read(text, "$.name")).isEqualTo("Editado " + suffix);
        assertThat((String) JsonPath.read(text, "$.categoryName")).isEqualTo("Audiovisual");
        assertThat((Integer) JsonPath.read(text, "$.totalUnits")).isEqualTo(8);
        assertThat((Integer) JsonPath.read(text, "$.version")).isEqualTo(1);
        assertThat(JsonPath.<Object>read(text, "$.description")).isNull();
        mvc.perform(as(get("/api/equipment/" + id), token)).andExpect(jsonPath("$.version").value(1))
                .andExpect(jsonPath("$.totalUnits").value(8));
    }

    @Test
    void anAdminCanEditToo() throws Exception {
        String suffix = unique();
        long id = create(tokenOf(Role.ENCARGADO), "ADE-" + suffix, "Equipo " + suffix, 2);
        Map<String, Object> edit = body("ADE-" + suffix, "Equipo " + suffix, 3);
        edit.put("version", 0);

        assertThat(send(put("/api/equipment/" + id), tokenOf(Role.ADMIN), edit).getResponse().getStatus())
                .isEqualTo(200);
    }

    @Test
    void editingWithAStaleVersionIsAConcurrentModification() throws Exception {
        String token = tokenOf(Role.ENCARGADO);
        String suffix = unique();
        long id = create(token, "VER-" + suffix, "Equipo " + suffix, 5);
        Map<String, Object> first = body("VER-" + suffix, "Primero " + suffix, 5);
        first.put("version", 0);
        assertThat(send(put("/api/equipment/" + id), token, first).getResponse().getStatus()).isEqualTo(200);
        Map<String, Object> stale = body("VER-" + suffix, "Segundo " + suffix, 5);
        stale.put("version", 0);

        MvcResult result = send(put("/api/equipment/" + id), token, stale);

        assertThat(result.getResponse().getStatus()).isEqualTo(409);
        assertThat(code(result)).isEqualTo("CONCURRENT_MODIFICATION");
        mvc.perform(as(get("/api/equipment/" + id), token)).andExpect(jsonPath("$.name").value("Primero " + suffix));
    }

    @Test
    void twoSimultaneousEditsWithTheSameVersionGiveOneSuccessAndConflictsNeverAServerError() throws Exception {
        String token = tokenOf(Role.ENCARGADO);
        String suffix = unique();
        long id = create(token, "SIM-" + suffix, "Equipo " + suffix, 5);
        int callers = 5;
        ExecutorService pool = Executors.newFixedThreadPool(callers);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<MvcResult>> results = new ArrayList<>();
        for (int i = 0; i < callers; i++) {
            int n = i;
            results.add(pool.submit(() -> {
                Map<String, Object> edit = body("SIM-" + suffix, "Edicion " + n + " " + suffix, 5);
                edit.put("version", 0);
                start.await();
                return send(put("/api/equipment/" + id), token, edit);
            }));
        }
        start.countDown();
        List<Integer> statuses = new ArrayList<>();
        for (Future<MvcResult> result : results) {
            MvcResult done = result.get();
            statuses.add(done.getResponse().getStatus());
            if (done.getResponse().getStatus() == 409) {
                assertThat(code(done)).isEqualTo("CONCURRENT_MODIFICATION");
            }
        }
        pool.shutdown();

        assertThat(statuses.stream().filter(s -> s == 200).count()).isEqualTo(1);
        assertThat(statuses.stream().filter(s -> s == 409).count()).isEqualTo(callers - 1);
        mvc.perform(as(get("/api/equipment/" + id), token)).andExpect(jsonPath("$.version").value(1));
    }

    @Test
    void editingWithoutVersionIsAValidationErrorOnThatField() throws Exception {
        String token = tokenOf(Role.ENCARGADO);
        String suffix = unique();
        long id = create(token, "NVE-" + suffix, "Equipo " + suffix, 5);

        MvcResult result = send(put("/api/equipment/" + id), token, body("NVE-" + suffix, "Equipo " + suffix, 5));

        assertThat(result.getResponse().getStatus()).isEqualTo(400);
        assertThat((String) JsonPath.read(result.getResponse().getContentAsString(), "$.errors[0].field"))
                .isEqualTo("version");
    }

    @Test
    void editingToACodeOfAnotherEquipmentIsRejectedButKeepingItsOwnCodeIsFine() throws Exception {
        String token = tokenOf(Role.ENCARGADO);
        String suffix = unique();
        long first = create(token, "OWN-A" + suffix, "Equipo A " + suffix, 2);
        create(token, "OWN-B" + suffix, "Equipo B " + suffix, 2);
        Map<String, Object> clash = body("own-b" + suffix, "Equipo A " + suffix, 2);
        clash.put("version", 0);
        Map<String, Object> same = body("OWN-A" + suffix, "Equipo A " + suffix, 3);
        same.put("version", 0);

        MvcResult rejected = send(put("/api/equipment/" + first), token, clash);
        MvcResult accepted = send(put("/api/equipment/" + first), token, same);

        assertThat(rejected.getResponse().getStatus()).isEqualTo(409);
        assertThat(code(rejected)).isEqualTo("INVENTORY_CODE_EXISTS");
        assertThat(accepted.getResponse().getStatus()).isEqualTo(200);
    }

    @Test
    void editingWithZeroUnitsOrAnUnknownCategoryIsA400() throws Exception {
        String token = tokenOf(Role.ENCARGADO);
        String suffix = unique();
        long id = create(token, "ZER-" + suffix, "Equipo " + suffix, 2);
        Map<String, Object> zero = body("ZER-" + suffix, "Equipo " + suffix, 0);
        zero.put("version", 0);
        Map<String, Object> noCategory = body("ZER-" + suffix, "Equipo " + suffix, 2);
        noCategory.put("categoryId", 999_999);
        noCategory.put("version", 0);

        MvcResult zeroResult = send(put("/api/equipment/" + id), token, zero);
        MvcResult categoryResult = send(put("/api/equipment/" + id), token, noCategory);

        assertThat(zeroResult.getResponse().getStatus()).isEqualTo(400);
        assertThat((String) JsonPath.read(zeroResult.getResponse().getContentAsString(), "$.errors[0].message"))
                .isEqualTo("Las unidades deben ser al menos 1");
        assertThat(categoryResult.getResponse().getStatus()).isEqualTo(400);
    }

    @Test
    void aMissingOrRetiredEquipmentIsNotFoundForDetailAndEdit() throws Exception {
        String token = tokenOf(Role.ENCARGADO);
        String suffix = unique();
        long id = create(token, "GON-" + suffix, "Equipo " + suffix, 2);
        jdbc.update("UPDATE equipment SET deleted_at = ? WHERE id = ?", LocalDateTime.now(), id);
        Map<String, Object> edit = body("GON-" + suffix, "Equipo " + suffix, 2);
        edit.put("version", 0);

        for (long missing : new long[] {id, 987_654_321L}) {
            mvc.perform(as(get("/api/equipment/" + missing), token)).andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("EQUIPMENT_NOT_FOUND"))
                    .andExpect(jsonPath("$.detail").value("Equipo no encontrado"));
            MvcResult result = send(put("/api/equipment/" + missing), token, edit);
            assertThat(result.getResponse().getStatus()).isEqualTo(404);
            assertThat(code(result)).isEqualTo("EQUIPMENT_NOT_FOUND");
        }
    }

    @Test
    void aNonNumericIdIsAMalformedRequest() throws Exception {
        mvc.perform(as(get("/api/equipment/abc"), tokenOf(Role.ENCARGADO))).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));
    }

    // ---------------------------------------------------------------- inventario

    @Test
    void theInventoryIsOrderedByNameThenIdAndPaginated() throws Exception {
        String token = tokenOf(Role.ENCARGADO);
        String suffix = unique();
        long b1 = create(token, "ORD-B1" + suffix, "Beta " + suffix, 1);
        long a = create(token, "ORD-A" + suffix, "Alfa " + suffix, 1);
        long b2 = create(token, "ORD-B2" + suffix, "Beta " + suffix, 1);
        long c = create(token, "ORD-C" + suffix, "Gamma " + suffix, 1);

        mvc.perform(as(get("/api/equipment/inventory").param("q", suffix), token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[*].id").value(contains((int) a, (int) b1, (int) b2, (int) c)))
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(20))
                .andExpect(jsonPath("$.totalElements").value(4))
                .andExpect(jsonPath("$.totalPages").value(1));
        mvc.perform(as(get("/api/equipment/inventory").param("q", suffix).param("size", "3").param("page", "1"), token))
                .andExpect(jsonPath("$.content[*].id").value(contains((int) c)))
                .andExpect(jsonPath("$.totalPages").value(2));
        mvc.perform(as(get("/api/equipment/inventory").param("q", suffix).param("size", "3"), token))
                .andExpect(jsonPath("$.content[*].id").value(contains((int) a, (int) b1, (int) b2)));
    }

    @Test
    void theInventoryCanBeSortedByCodeAndRejectsOtherSorts() throws Exception {
        String token = tokenOf(Role.ADMIN);
        String suffix = unique();
        long second = create(token, "SRT-2" + suffix, "Aaa " + suffix, 1);
        long first = create(token, "SRT-1" + suffix, "Zzz " + suffix, 1);

        mvc.perform(as(get("/api/equipment/inventory").param("q", suffix).param("sort", "inventoryCode,asc"), token))
                .andExpect(jsonPath("$.content[*].id").value(contains((int) first, (int) second)));
        mvc.perform(as(get("/api/equipment/inventory").param("q", suffix).param("sort", "inventoryCode,desc"), token))
                .andExpect(jsonPath("$.content[*].id").value(contains((int) second, (int) first)));
        for (String sort : List.of("totalUnits", "category.name", "deletedAt,desc")) {
            mvc.perform(as(get("/api/equipment/inventory").param("sort", sort), token))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                    .andExpect(jsonPath("$.errors[0].field").value("sort"));
        }
    }

    @Test
    void theInventoryFiltersByTextIgnoringCaseAndAccentsAndByCategory() throws Exception {
        String token = tokenOf(Role.ENCARGADO);
        String suffix = unique();
        long laptop = create(token, "FLT-1" + suffix, "Cámara Canon " + suffix, 1);
        Map<String, Object> other = body("FLT-2" + suffix, "Microscopio " + suffix, 1);
        other.put("categoryId", categoryId("Laboratorio"));
        MvcResult microscope = send(post("/api/equipment"), token, other);
        long microscopeId = ((Number) JsonPath.read(microscope.getResponse().getContentAsString(), "$.id")).longValue();

        mvc.perform(as(get("/api/equipment/inventory").param("q", "CAMARA CANON " + suffix), token))
                .andExpect(jsonPath("$.content[*].id").value(contains((int) laptop)));
        mvc.perform(as(get("/api/equipment/inventory").param("q", suffix)
                        .param("categoryId", String.valueOf(categoryId("Laboratorio"))), token))
                .andExpect(jsonPath("$.content[*].id").value(contains((int) microscopeId)));
        mvc.perform(as(get("/api/equipment/inventory").param("q", "%"), token))
                .andExpect(jsonPath("$.totalElements").value(
                        jdbc.queryForObject("SELECT COUNT(*) FROM equipment WHERE deleted_at IS NULL AND name LIKE '%!%%' ESCAPE '!'",
                                Integer.class)));
    }

    @Test
    void theInventoryExcludesRetiredEquipment() throws Exception {
        String token = tokenOf(Role.ENCARGADO);
        String suffix = unique();
        long id = create(token, "BAJ-" + suffix, "Equipo " + suffix, 1);
        jdbc.update("UPDATE equipment SET deleted_at = ? WHERE id = ?", LocalDateTime.now(), id);

        mvc.perform(as(get("/api/equipment/inventory").param("q", suffix), token))
                .andExpect(jsonPath("$.content", hasSize(0)));
    }

    @Test
    void theInventoryCapsThePageSizeAtFiftyAndRejectsInvalidFilters() throws Exception {
        String token = tokenOf(Role.ENCARGADO);

        mvc.perform(as(get("/api/equipment/inventory").param("size", "500"), token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.size").value(50));
        mvc.perform(as(get("/api/equipment/inventory").param("q", "x".repeat(121)), token))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors[0].field").value("q"));
        MvcResult badStatus = mvc.perform(as(get("/api/equipment/inventory").param("status", "BAJA"), token))
                .andReturn();
        assertThat(badStatus.getResponse().getStatus()).isEqualTo(400);
        assertThat(badStatus.getResponse().getContentAsString()).doesNotContain("Failed to convert", "co.prestalab");
        assertThat((String) JsonPath.read(badStatus.getResponse().getContentAsString(), "$.errors[0].field"))
                .isEqualTo("status");
        assertThat((String) JsonPath.read(badStatus.getResponse().getContentAsString(), "$.errors[0].message"))
                .isEqualTo("El valor no es válido");
        mvc.perform(as(get("/api/equipment/inventory").param("categoryId", "abc"), token))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].field").value("categoryId"))
                .andExpect(jsonPath("$.errors[0].message").value("El valor no es válido"));
    }

    @Test
    void theAvailabilitySearchAndTheRetirementAreNotPartOfThisStory() throws Exception {
        String token = tokenOf(Role.ENCARGADO);

        mvc.perform(as(get("/api/equipment"), token)).andExpect(status().isMethodNotAllowed());
        mvc.perform(as(delete("/api/equipment/1"), token)).andExpect(status().isMethodNotAllowed());
    }
}
