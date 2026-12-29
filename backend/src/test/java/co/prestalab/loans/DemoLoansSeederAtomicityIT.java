package co.prestalab.loans;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import co.prestalab.auth.service.AccountProvisioningService;
import co.prestalab.loans.seed.DemoLoansSeeder;
import co.prestalab.shared.security.Role;
import co.prestalab.support.AbstractMySqlIT;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;

/**
 * PLAB-25: la siembra de prestamos es todo o nada. La base es propia y arranca sin cuentas demo (sin
 * {@code SEED_PASSWORD}), asi que el sembrador no hizo nada al iniciar; la prueba crea las cuentas, rompe un equipo que
 * se usa en el ultimo prestamo (cuando ya hay prestamos, historial, lineas y alertas escritos) y comprueba que el fallo
 * no deja ni una fila y que la siguiente ejecucion siembra completo en vez de tomar los datos por "ya sembrados".
 */
@SpringBootTest
@ActiveProfiles({"dev", "demo"})
@TestPropertySource(properties = "prestalab.auth.seed-password=")
class DemoLoansSeederAtomicityIT extends AbstractMySqlIT {

    private static final DriverManagerDataSource DATABASE = isolatedDatabase("it_demo_loans_atomic");

    /** La unica fuente de datos del contexto es la base propia: sustituye a la del contenedor compartido. */
    @TestConfiguration
    static class IsolatedDatabaseConfig {
        @Bean
        DataSource dataSource() {
            return DATABASE;
        }
    }

    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private DemoLoansSeeder seeder;
    @Autowired
    private AccountProvisioningService provisioning;

    private int count(String table) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM " + table, Integer.class);
    }

    @Test
    void aFailureHalfwayLeavesNothingAndTheNextRunSeedsEverything() {
        assertThat(jdbc.queryForObject("SELECT DATABASE()", String.class)).startsWith("it_demo_loans_atomic_");
        assertThat(count("loans")).isZero();
        for (String[] account : new String[][] {{"encargado1", "ENCARGADO"}, {"encargado2", "ENCARGADO"},
                {"estudiante1", "ESTUDIANTE"}, {"estudiante2", "ESTUDIANTE"}, {"estudiante3", "ESTUDIANTE"}}) {
            provisioning.provisionIfMissing(account[0] + " Demo", account[0] + ".demo@institucion.edu",
                    "SemillaPrueba2024", Role.valueOf(account[1]));
        }
        // DEMO-CMP-003 solo lo usa el ultimo prestamo de baja: los anteriores y sus alertas ya estan escritos.
        jdbc.update("UPDATE equipment SET inventory_code = 'DEMO-CMP-003-X' WHERE inventory_code = 'DEMO-CMP-003'");

        assertThatThrownBy(() -> seeder.run(new DefaultApplicationArguments()))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("DEMO-CMP-003");

        assertThat(count("loans")).isZero();
        assertThat(count("loan_items")).isZero();
        assertThat(count("loan_status_history")).isZero();
        assertThat(count("loan_item_returns")).isZero();
        assertThat(count("notifications")).isZero();

        jdbc.update("UPDATE equipment SET inventory_code = 'DEMO-CMP-003' WHERE inventory_code = 'DEMO-CMP-003-X'");
        seeder.run(new DefaultApplicationArguments());

        assertThat(count("loans")).isEqualTo(14);
        assertThat(count("notifications")).isEqualTo(4);
    }
}
