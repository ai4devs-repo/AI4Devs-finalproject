package co.prestalab.loans.dto;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Locale;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.validation.beanvalidation.LocalValidatorFactoryBean;

/** Escenarios 3 a 6 y 9 de HU-04: textos exactos y campo de cada error. Hoy es el 15 de noviembre. */
class LoanRequestValidationTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-11-15T15:00:00Z"), ZoneId.of("America/Bogota"));

    private AnnotationConfigApplicationContext context;
    private LocalValidatorFactoryBean validator;

    @BeforeEach
    void setUp() {
        Locale.setDefault(Locale.forLanguageTag("es-CO"));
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

    private static LoanRequest request(LocalDate start, LocalDate end, LoanItemRequest... items) {
        return new LoanRequest(start, end, List.of(items));
    }

    private List<String> messages(LoanRequest request) {
        return validator.validate(request).stream().map(v -> v.getPropertyPath() + ": " + v.getMessage()).sorted()
                .toList();
    }

    @Test
    void aValidRequestHasNoErrors() {
        assertThat(messages(request(d(15), d(15), new LoanItemRequest(1L, 1)))).isEmpty();
        assertThat(messages(request(d(16), d(22), new LoanItemRequest(1L, 3), new LoanItemRequest(2L, 1)))).isEmpty();
    }

    @Test
    void anEightDayRangeIsRejectedOnEndDate() {
        assertThat(messages(request(d(16), d(23), new LoanItemRequest(1L, 1))))
                .containsExactly("endDate: El rango máximo es de 7 días");
    }

    @Test
    void anEndBeforeTheStartIsRejectedOnEndDate() {
        assertThat(messages(request(d(20), d(18), new LoanItemRequest(1L, 1))))
                .containsExactly("endDate: La fecha fin no puede ser anterior a la fecha inicio");
    }

    @Test
    void aStartBeforeTodayIsRejectedOnStartDate() {
        assertThat(messages(request(d(14), d(16), new LoanItemRequest(1L, 1))))
                .containsExactly("startDate: La fecha de inicio no puede ser anterior a hoy");
    }

    @Test
    void aQuantityOfZeroIsRejectedOnTheItem() {
        assertThat(messages(request(d(16), d(17), new LoanItemRequest(1L, 0))))
                .containsExactly("items[0].quantity: La cantidad debe ser al menos 1");
    }

    @Test
    void missingFieldsAreRequired() {
        assertThat(messages(new LoanRequest(null, null, null))).containsExactly(
                "endDate: Este campo es obligatorio", "items: Este campo es obligatorio",
                "startDate: Este campo es obligatorio");
        assertThat(messages(request(d(16), d(17)))).containsExactly("items: Este campo es obligatorio");
        assertThat(messages(request(d(16), d(17), new LoanItemRequest(null, null)))).containsExactly(
                "items[0].equipmentId: Este campo es obligatorio", "items[0].quantity: Este campo es obligatorio");
    }
}
