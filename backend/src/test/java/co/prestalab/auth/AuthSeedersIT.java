package co.prestalab.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import co.prestalab.auth.seed.DemoAccountsSeeder;
import co.prestalab.auth.service.AccountProvisioningService;
import co.prestalab.auth.service.AccountProvisioningService.BootstrapResult;
import co.prestalab.support.AbstractMySqlIT;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

/** Sembrador de cuentas de demostracion sobre MySQL real: crea, es idempotente y no toca lo existente. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("dev")
@TestPropertySource(properties = "prestalab.auth.seed-password=SemillaPrueba2024")
class AuthSeedersIT extends AbstractMySqlIT {

    private static final String SEED_VALUE = "SemillaPrueba2024";
    private static final List<String> EMAILS = List.of("admin.demo@institucion.edu",
            "encargado1.demo@institucion.edu", "encargado2.demo@institucion.edu", "estudiante1.demo@institucion.edu",
            "estudiante2.demo@institucion.edu", "estudiante3.demo@institucion.edu");

    @Autowired
    private DemoAccountsSeeder seeder;
    @Autowired
    private AccountProvisioningService provisioning;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private MockMvc mvc;

    private int demoCount() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM users WHERE email LIKE '%.demo@institucion.edu'",
                Integer.class);
    }

    @Test
    void startupSeedsOneAdminTwoStaffAndThreeStudentsWithBcryptNotThePlainPassword() {
        assertThat(demoCount()).isEqualTo(6);
        assertThat(jdbc.queryForList("SELECT role FROM users WHERE email LIKE '%.demo@institucion.edu' ORDER BY email",
                String.class)).containsExactly("ADMIN", "ENCARGADO", "ENCARGADO", "ESTUDIANTE", "ESTUDIANTE",
                "ESTUDIANTE");
        for (String hash : jdbc.queryForList("SELECT password_hash FROM users WHERE email LIKE '%.demo@institucion.edu'",
                String.class)) {
            assertThat(hash).startsWith("$2").doesNotContain(SEED_VALUE);
        }
    }

    @Test
    void everySeededAccountCanLogInWithTheSeedPasswordAndGetsItsRole() throws Exception {
        String[] roles = {"ADMIN", "ENCARGADO", "ENCARGADO", "ESTUDIANTE", "ESTUDIANTE", "ESTUDIANTE"};
        for (int i = 0; i < EMAILS.size(); i++) {
            mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                            .content("{\"email\":\"%s\",\"password\":\"%s\"}".formatted(EMAILS.get(i), SEED_VALUE)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.user.role").value(roles[i]));
        }
    }

    @Test
    void runningTheSeederAgainChangesNothingAndNeverReactivatesOrRewritesAccounts() throws Exception {
        Map<String, Object> before = jdbc.queryForMap(
                "SELECT id, password_hash FROM users WHERE email = 'estudiante3.demo@institucion.edu'");
        jdbc.update("UPDATE users SET deleted_at = NOW() WHERE email = 'estudiante3.demo@institucion.edu'");
        int countBefore = demoCount();

        seeder.run(new DefaultApplicationArguments());
        seeder.run(new DefaultApplicationArguments());

        assertThat(demoCount()).isEqualTo(countBefore);
        Map<String, Object> after = jdbc.queryForMap(
                "SELECT id, password_hash, deleted_at FROM users WHERE email = 'estudiante3.demo@institucion.edu'");
        assertThat(after.get("id")).isEqualTo(before.get("id"));
        assertThat(after.get("password_hash")).isEqualTo(before.get("password_hash"));
        assertThat(after.get("deleted_at")).isNotNull();
        // Dejar la cuenta como estaba para las demas pruebas de la clase.
        jdbc.update("UPDATE users SET deleted_at = NULL WHERE email = 'estudiante3.demo@institucion.edu'");
    }

    @Test
    void bootstrapDoesNotCreateAnAdminWhenOneIsActiveAndReleasesItsNamedLock() {
        BootstrapResult result = provisioning.bootstrapAdminIfNone("primer.admin@institucion.edu", "Primer Admin",
                "$2a$10$" + "a".repeat(53));

        assertThat(result).isEqualTo(BootstrapResult.ALREADY_PRESENT);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM users WHERE email = 'primer.admin@institucion.edu'",
                Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT IS_FREE_LOCK('prestalab_admin_bootstrap')", Integer.class)).isEqualTo(1);
    }
}
