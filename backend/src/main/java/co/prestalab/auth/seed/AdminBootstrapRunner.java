package co.prestalab.auth.seed;

import co.prestalab.auth.security.BootstrapAdminProperties;
import co.prestalab.auth.service.AccountProvisioningService;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * Primer ADMIN de produccion (ADR 2.6.8, RN-01a.4), en los perfiles distintos de {@code dev}. Crea la cuenta con
 * {@code BOOTSTRAP_ADMIN_*} solo si no hay ningun ADMIN activo (con {@code demo}, la cuenta ADMIN de prueba ya
 * cuenta). Idempotente. Si faltan variables o el hash no es BCrypt, no falla el arranque: avisa. Nunca registra el
 * hash ni la contrasena.
 */
@Component
@Profile("!dev")
@Order(DemoAccountsSeeder.ORDER + 10)
@RequiredArgsConstructor
public class AdminBootstrapRunner implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(AdminBootstrapRunner.class);

    private final AccountProvisioningService provisioning;
    private final BootstrapAdminProperties properties;

    @Override
    public void run(ApplicationArguments args) {
        AccountProvisioningService.BootstrapResult result = provisioning.bootstrapAdminIfNone(
                properties.email(), properties.name(), properties.passwordHash());
        switch (result) {
            case CREATED -> log.info("admin_bootstrap result=CREATED");
            case ALREADY_PRESENT -> log.debug("admin_bootstrap result=ALREADY_PRESENT");
            case MISSING_CONFIGURATION -> log.warn(
                    "admin_bootstrap result=MISSING_CONFIGURATION: define BOOTSTRAP_ADMIN_EMAIL, _NAME y _PASSWORD_HASH "
                            + "si aun no existe un ADMIN");
            case INVALID_HASH -> log.warn("admin_bootstrap result=INVALID_HASH: BOOTSTRAP_ADMIN_PASSWORD_HASH no es BCrypt");
            case EMAIL_TAKEN -> log.error(
                    "admin_bootstrap result=EMAIL_TAKEN: el correo ya existe con otro rol o dado de baja; corrige la variable");
        }
    }
}
