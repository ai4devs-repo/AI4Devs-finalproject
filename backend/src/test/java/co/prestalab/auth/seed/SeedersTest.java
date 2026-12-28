package co.prestalab.auth.seed;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import co.prestalab.auth.security.AuthSecrets;
import co.prestalab.auth.security.BootstrapAdminProperties;
import co.prestalab.auth.service.AccountProvisioningService;
import co.prestalab.auth.service.AccountProvisioningService.BootstrapResult;
import co.prestalab.shared.security.Role;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.context.annotation.Profile;
import org.springframework.core.annotation.Order;

@ExtendWith(MockitoExtension.class)
class SeedersTest {

    private static final String SEED_VALUE = "Semilla2024";

    @Mock
    private AccountProvisioningService provisioning;

    @Test
    void demoSeederCreatesOneAdminTwoStaffAndThreeStudentsWithTheSeedPassword() {
        when(provisioning.isAcceptableSeedPassword(SEED_VALUE)).thenReturn(true);
        when(provisioning.provisionIfMissing(anyString(), anyString(), eq(SEED_VALUE), any())).thenReturn(true);

        new DemoAccountsSeeder(provisioning, new AuthSecrets("x".repeat(32), SEED_VALUE))
                .run(new DefaultApplicationArguments());

        List<String> emails = DemoAccountsSeeder.ACCOUNTS.stream().map(DemoAccountsSeeder.DemoAccount::email).toList();
        assertThat(emails).containsExactly("admin.demo@institucion.edu", "encargado1.demo@institucion.edu",
                "encargado2.demo@institucion.edu", "estudiante1.demo@institucion.edu",
                "estudiante2.demo@institucion.edu", "estudiante3.demo@institucion.edu");
        assertThat(DemoAccountsSeeder.ACCOUNTS.stream().filter(a -> a.role() == Role.ADMIN)).hasSize(1);
        assertThat(DemoAccountsSeeder.ACCOUNTS.stream().filter(a -> a.role() == Role.ENCARGADO)).hasSize(2);
        assertThat(DemoAccountsSeeder.ACCOUNTS.stream().filter(a -> a.role() == Role.ESTUDIANTE)).hasSize(3);
        verify(provisioning, times(6)).provisionIfMissing(anyString(), anyString(), eq(SEED_VALUE), any());
    }

    @Test
    void demoSeederCreatesNothingWithoutAValidSeedPassword() {
        when(provisioning.isAcceptableSeedPassword("")).thenReturn(false);

        new DemoAccountsSeeder(provisioning, new AuthSecrets("x".repeat(32), "")).run(new DefaultApplicationArguments());

        verify(provisioning, never()).provisionIfMissing(anyString(), anyString(), anyString(), any());
    }

    @Test
    void demoSeederIsOnlyActiveInDevOrDemoAndRunsBeforeTheAdminBootstrap() {
        assertThat(DemoAccountsSeeder.class.getAnnotation(Profile.class).value()).containsExactly("dev | demo");
        assertThat(AdminBootstrapRunner.class.getAnnotation(Profile.class).value()).containsExactly("!dev");
        assertThat(AdminBootstrapRunner.class.getAnnotation(Order.class).value())
                .isGreaterThan(DemoAccountsSeeder.class.getAnnotation(Order.class).value());
    }

    @Test
    void bootstrapRunnerPassesTheVariablesAndNeverFailsTheStartup() {
        for (BootstrapResult result : BootstrapResult.values()) {
            when(provisioning.bootstrapAdminIfNone("a@institucion.edu", "Root", "$2a$hash")).thenReturn(result);

            new AdminBootstrapRunner(provisioning, new BootstrapAdminProperties("a@institucion.edu", "Root", "$2a$hash"))
                    .run(new DefaultApplicationArguments());
        }
        verify(provisioning, times(BootstrapResult.values().length))
                .bootstrapAdminIfNone("a@institucion.edu", "Root", "$2a$hash");
    }

    @Test
    void bootstrapPropertiesAreCompleteOnlyWithAllThreeValues() {
        assertThat(new BootstrapAdminProperties("a", "b", "c").isComplete()).isTrue();
        assertThat(new BootstrapAdminProperties("a", "", "c").isComplete()).isFalse();
    }
}
