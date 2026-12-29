package co.prestalab.auth.domain;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import java.util.Locale;

/** Regla pura de RN-01a.1: parte local no vacia, sin espacios ni arrobas, y dominio institucional (sin distinguir mayusculas). */
public class InstitutionalEmailValidator implements ConstraintValidator<InstitutionalEmail, String> {

    public static final String INSTITUTIONAL_DOMAIN = "@institucion.edu";

    @Override
    public boolean isValid(String value, ConstraintValidatorContext context) {
        return value == null || value.isBlank() || isInstitutional(value);
    }

    public static boolean isInstitutional(String email) {
        String normalized = email.trim().toLowerCase(Locale.ROOT);
        if (!normalized.endsWith(INSTITUTIONAL_DOMAIN)) {
            return false;
        }
        String local = normalized.substring(0, normalized.length() - INSTITUTIONAL_DOMAIN.length());
        return !local.isEmpty() && local.chars().noneMatch(c -> c == '@' || Character.isWhitespace(c));
    }
}
