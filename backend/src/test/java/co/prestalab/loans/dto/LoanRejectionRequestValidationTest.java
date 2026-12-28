package co.prestalab.loans.dto;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import java.util.List;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** RN-05a.2 y escenario 3 de HU-05a: el motivo del rechazo tiene de 10 a 250 caracteres. */
class LoanRejectionRequestValidationTest {

    private static final String MESSAGE = "El motivo debe tener entre 10 y 250 caracteres";
    private static ValidatorFactory factory;
    private static Validator validator;

    @BeforeAll
    static void setUp() {
        factory = Validation.buildDefaultValidatorFactory();
        validator = factory.getValidator();
    }

    @AfterAll
    static void tearDown() {
        factory.close();
    }

    private static List<String> messages(String reason) {
        return validator.validate(new LoanRejectionRequest(reason)).stream()
                .map(v -> v.getPropertyPath() + ": " + v.getMessage()).toList();
    }

    @Test
    void aReasonOfTenToTwoHundredFiftyCharactersIsValid() {
        assertThat(messages("Equipo reservado para examen")).isEmpty();
        assertThat(messages("x".repeat(10))).isEmpty();
        assertThat(messages("x".repeat(250))).isEmpty();
    }

    @Test
    void aShortReasonIsRejectedWithTheExactMessage() {
        assertThat(messages("No")).containsExactly("reason: " + MESSAGE);
        assertThat(messages("x".repeat(9))).containsExactly("reason: " + MESSAGE);
    }

    @Test
    void aLongReasonIsRejectedWithTheExactMessage() {
        assertThat(messages("x".repeat(251))).containsExactly("reason: " + MESSAGE);
    }

    @Test
    void aMissingReasonIsRejectedWithTheSameMessage() {
        assertThat(messages(null)).containsExactly("reason: " + MESSAGE);
    }
}
