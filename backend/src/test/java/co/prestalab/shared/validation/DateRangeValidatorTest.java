package co.prestalab.shared.validation;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.validation.ConstraintViolation;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.validation.beanvalidation.LocalValidatorFactoryBean;

class DateRangeValidatorTest {

    /** Hoy = 2026-11-10 en Bogota. */
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-11-10T15:00:00Z"), ZoneId.of("America/Bogota"));
    private AnnotationConfigApplicationContext context;
    private LocalValidatorFactoryBean validator;

    @ValidDateRange
    record Loan(LocalDate startDate, LocalDate endDate) {}

    @ValidDateRange(startField = "from", endField = "to", notBeforeToday = false)
    record Filter(LocalDate from, LocalDate to) {}

    @BeforeEach
    void setUp() {
        context = new AnnotationConfigApplicationContext();
        context.registerBean(Clock.class, () -> CLOCK);
        context.registerBean(LocalValidatorFactoryBean.class);
        context.refresh();
        validator = context.getBean(LocalValidatorFactoryBean.class);
    }

    @AfterEach
    void tearDown() {
        context.close();
    }

    private static LocalDate d(int day) {
        return LocalDate.of(2026, 11, day);
    }

    private <T> Set<String> messages(T target) {
        return validator.validate(target).stream()
                .map(v -> v.getPropertyPath() + ": " + v.getMessage()).collect(Collectors.toSet());
    }

    @Test
    void validRangesPass() {
        assertThat(validator.validate(new Loan(d(10), d(10)))).isEmpty();
        assertThat(validator.validate(new Loan(d(10), d(16)))).isEmpty(); // 7 dias: valido
    }

    @Test
    void eightDaysIsRejectedOnTheEndField() {
        assertThat(messages(new Loan(d(10), d(17)))).containsExactly("endDate: El rango máximo es de 7 días");
    }

    @Test
    void endBeforeStartIsRejectedOnTheEndField() {
        assertThat(messages(new Loan(d(12), d(11))))
                .containsExactly("endDate: La fecha fin no puede ser anterior a la fecha inicio");
    }

    @Test
    void startBeforeTodayIsRejectedOnTheStartField() {
        assertThat(messages(new Loan(d(9), d(10)))).containsExactly("startDate: La fecha de inicio no puede ser anterior a hoy");
    }

    @Test
    void startToday_isAllowed() {
        assertThat(validator.validate(new Loan(d(10), d(11)))).isEmpty();
    }

    @Test
    void nullDatesAreLeftToNotNull() {
        assertThat(validator.validate(new Loan(null, null))).isEmpty();
        assertThat(validator.validate(new Loan(d(10), null))).isEmpty();
    }

    @Test
    void filtersAcceptPastDatesAndUseTheirOwnFieldNames() {
        assertThat(validator.validate(new Filter(d(1), d(5)))).isEmpty();
        Set<ConstraintViolation<Filter>> violations = validator.validate(new Filter(d(5), d(1)));
        assertThat(violations).singleElement().satisfies(v -> {
            assertThat(v.getPropertyPath()).hasToString("to");
            assertThat(v.getMessage()).isEqualTo("La fecha fin no puede ser anterior a la fecha inicio");
        });
    }
}
