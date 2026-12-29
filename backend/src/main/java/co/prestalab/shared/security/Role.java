package co.prestalab.shared.security;

/** Roles del sistema. La autoridad de Spring Security es {@code ROLE_<nombre>}. */
public enum Role {
    ESTUDIANTE,
    ENCARGADO,
    ADMIN;

    public String authority() {
        return "ROLE_" + name();
    }
}
