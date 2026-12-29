package co.prestalab.auth.domain;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;
import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * RN-01a.1: el correo debe terminar en {@value InstitutionalEmailValidator#INSTITUTIONAL_DOMAIN}. Un valor vacio no se
 * evalua aqui (lo cubre {@code @NotBlank}) para no repetir mensajes.
 */
@Documented
@Constraint(validatedBy = InstitutionalEmailValidator.class)
@Target({ElementType.FIELD, ElementType.RECORD_COMPONENT, ElementType.PARAMETER})
@Retention(RetentionPolicy.RUNTIME)
public @interface InstitutionalEmail {

    String message() default "{co.prestalab.validation.InstitutionalEmail.message}";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};
}
