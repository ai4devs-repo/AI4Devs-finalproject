package co.prestalab.shared.validation;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;
import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Convenciones comunes de rango de fechas (ambas incluidas): fin no anterior a inicio, maximo {@code maxDays}
 * (fin - inicio + 1) y, si {@code notBeforeToday}, inicio no anterior a hoy segun el {@code Clock}.
 * Cada mensaje se asocia al campo afectado ({@code endDate}/{@code to} o {@code startDate}/{@code from}).
 * Un valor nulo se deja a {@code @NotNull}.
 */
@Documented
@Constraint(validatedBy = DateRangeValidator.class)
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
public @interface ValidDateRange {

    String message() default "{co.prestalab.validation.ValidDateRange.endBeforeStart}";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};

    String startField() default "startDate";

    String endField() default "endDate";

    int maxDays() default 7;

    boolean notBeforeToday() default true;
}
