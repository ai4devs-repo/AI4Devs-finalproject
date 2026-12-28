package co.prestalab.shared.validation;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import java.lang.reflect.RecordComponent;
import java.time.Clock;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import lombok.RequiredArgsConstructor;

/** Validador de {@link ValidDateRange}; recibe el {@link Clock} inyectado por Spring (nunca {@code LocalDate.now()}). */
@RequiredArgsConstructor
public class DateRangeValidator implements ConstraintValidator<ValidDateRange, Object> {

    private static final String END_BEFORE_START = "{co.prestalab.validation.ValidDateRange.endBeforeStart}";
    private static final String START_BEFORE_TODAY = "{co.prestalab.validation.ValidDateRange.startBeforeToday}";
    private static final String TOO_LONG = "{co.prestalab.validation.ValidDateRange.tooLong}";

    private final Clock clock;
    private ValidDateRange constraint;

    @Override
    public void initialize(ValidDateRange constraintAnnotation) {
        this.constraint = constraintAnnotation;
    }

    @Override
    public boolean isValid(Object value, ConstraintValidatorContext context) {
        if (value == null) {
            return true;
        }
        LocalDate start = read(value, constraint.startField());
        LocalDate end = read(value, constraint.endField());
        context.disableDefaultConstraintViolation();
        boolean valid = true;
        if (start != null && end != null && end.isBefore(start)) {
            valid = violation(context, END_BEFORE_START, constraint.endField());
        } else if (start != null && end != null
                && ChronoUnit.DAYS.between(start, end) + 1 > constraint.maxDays()) {
            valid = violation(context, TOO_LONG, constraint.endField());
        }
        if (constraint.notBeforeToday() && start != null && start.isBefore(LocalDate.now(clock))) {
            valid = violation(context, START_BEFORE_TODAY, constraint.startField());
        }
        return valid;
    }

    private static boolean violation(ConstraintValidatorContext context, String template, String field) {
        context.buildConstraintViolationWithTemplate(template).addPropertyNode(field).addConstraintViolation();
        return false;
    }

    private static LocalDate read(Object target, String component) {
        RecordComponent[] components = target.getClass().getRecordComponents();
        if (components == null) {
            throw new IllegalStateException("@ValidDateRange solo se aplica a records: " + target.getClass().getName());
        }
        for (RecordComponent candidate : components) {
            if (candidate.getName().equals(component)) {
                try {
                    return (LocalDate) candidate.getAccessor().invoke(target);
                } catch (ReflectiveOperationException ex) {
                    throw new IllegalStateException("No se pudo leer " + component, ex);
                }
            }
        }
        throw new IllegalStateException("El tipo " + target.getClass().getSimpleName()
                + " debe ser un record con el componente " + component);
    }
}
