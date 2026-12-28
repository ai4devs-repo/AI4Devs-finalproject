package co.prestalab.catalog.dto;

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

/** RN-03.5 y escenarios 7 a 9 de HU-03: textos exactos y campo al que va cada error. Hoy es el 15 de noviembre. */
class EquipmentAvailabilityRequestValidationTest {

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

    private List<String> messages(EquipmentAvailabilityRequest request) {
        return validator.validate(request).stream().map(v -> v.getPropertyPath() + ": " + v.getMessage()).sorted()
                .toList();
    }

    @Test
    void aRangeOfUpToSevenDaysStartingTodayIsValid() {
        assertThat(messages(new EquipmentAvailabilityRequest("cámara", 2L, d(15), d(15)))).isEmpty();
        assertThat(messages(new EquipmentAvailabilityRequest(null, null, d(16), d(22)))).isEmpty();
    }

    @Test
    void anEightDayRangeIsRejectedOnTo() {
        assertThat(messages(new EquipmentAvailabilityRequest(null, null, d(16), d(23))))
                .containsExactly("to: El rango máximo es de 7 días");
    }

    @Test
    void anInvertedRangeIsRejectedOnTo() {
        assertThat(messages(new EquipmentAvailabilityRequest(null, null, d(20), d(18))))
                .containsExactly("to: La fecha fin no puede ser anterior a la fecha inicio");
    }

    @Test
    void aStartBeforeTodayIsRejectedOnFrom() {
        assertThat(messages(new EquipmentAvailabilityRequest(null, null, d(14), d(16))))
                .containsExactly("from: La fecha de inicio no puede ser anterior a hoy");
    }

    @Test
    void aPastInvertedRangeReportsBothFields() {
        assertThat(messages(new EquipmentAvailabilityRequest(null, null, d(12), d(10)))).containsExactly(
                "from: La fecha de inicio no puede ser anterior a hoy",
                "to: La fecha fin no puede ser anterior a la fecha inicio");
    }

    @Test
    void bothDatesAreRequired() {
        assertThat(messages(new EquipmentAvailabilityRequest(null, null, null, null))).containsExactly(
                "from: Este campo es obligatorio", "to: Este campo es obligatorio");
    }

    @Test
    void theSearchTextCannotExceedOneHundredTwentyCharacters() {
        assertThat(messages(new EquipmentAvailabilityRequest("x".repeat(121), null, d(15), d(16))))
                .containsExactly("q: No puede superar 120 caracteres");
    }
}
