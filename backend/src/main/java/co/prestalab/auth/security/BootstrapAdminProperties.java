package co.prestalab.auth.security;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/** Primer ADMIN de produccion (ADR 2.6.8): variables {@code BOOTSTRAP_ADMIN_*}. El hash nunca se imprime. */
@ConfigurationProperties(prefix = "prestalab.auth.bootstrap-admin")
public record BootstrapAdminProperties(
        @DefaultValue("") String email,
        @DefaultValue("") String name,
        /** Hash BCrypt generado fuera del sistema, nunca la contrasena en claro. */
        @DefaultValue("") String passwordHash) {

    public boolean isComplete() {
        return !email.isBlank() && !name.isBlank() && !passwordHash.isBlank();
    }

    @Override
    public String toString() {
        return "BootstrapAdminProperties[REDACTED]";
    }
}
