package co.prestalab.auth.seed;

import co.prestalab.auth.security.AuthSecrets;
import co.prestalab.auth.service.AccountProvisioningService;
import co.prestalab.shared.security.Role;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * Cuentas de demostracion (ADR 2.8): 1 ADMIN, 2 ENCARGADO y 3 ESTUDIANTE, solo con los perfiles {@code dev} o
 * {@code demo}, despues de Flyway. La contrasena sale de {@code SEED_PASSWORD} (nunca del codigo ni de los logs).
 * Idempotente: crea las que faltan y no modifica las existentes. Sin {@code SEED_PASSWORD} valida (RN-01a.3) no crea
 * nada y registra un aviso.
 */
@Component
@Profile("dev | demo")
@Order(DemoAccountsSeeder.ORDER)
@RequiredArgsConstructor
public class DemoAccountsSeeder implements ApplicationRunner {

    /** Antes que {@link AdminBootstrapRunner} y que el sembrador de prestamos de {@code loans}. */
    public static final int ORDER = 10;

    private static final Logger log = LoggerFactory.getLogger(DemoAccountsSeeder.class);

    /** Cuenta de demostracion: correo, nombre ficticio y rol. */
    record DemoAccount(String email, String fullName, Role role) {}

    static final List<DemoAccount> ACCOUNTS = List.of(
            new DemoAccount("admin.demo@institucion.edu", "Administrador Demo", Role.ADMIN),
            new DemoAccount("encargado1.demo@institucion.edu", "Encargado Uno Demo", Role.ENCARGADO),
            new DemoAccount("encargado2.demo@institucion.edu", "Encargado Dos Demo", Role.ENCARGADO),
            new DemoAccount("estudiante1.demo@institucion.edu", "Estudiante Uno Demo", Role.ESTUDIANTE),
            new DemoAccount("estudiante2.demo@institucion.edu", "Estudiante Dos Demo", Role.ESTUDIANTE),
            new DemoAccount("estudiante3.demo@institucion.edu", "Estudiante Tres Demo", Role.ESTUDIANTE));

    private final AccountProvisioningService provisioning;
    private final AuthSecrets secrets;

    @Override
    public void run(ApplicationArguments args) {
        String password = secrets.seedPassword();
        if (!provisioning.isAcceptableSeedPassword(password)) {
            log.warn("demo_accounts_skipped reason=SEED_PASSWORD_MISSING_OR_WEAK");
            return;
        }
        int created = 0;
        for (DemoAccount account : ACCOUNTS) {
            if (provisioning.provisionIfMissing(account.fullName(), account.email(), password, account.role())) {
                created++;
            }
        }
        log.info("demo_accounts_seeded created={} total={}", created, ACCOUNTS.size());
    }
}
