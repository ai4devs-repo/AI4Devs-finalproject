package co.prestalab.auth.dto;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import java.util.List;
import java.util.Locale;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Reglas RN-01a.1 y RN-01a.3 con los mensajes exactos de HU-01a. */
class RegisterRequestValidationTest {

    private static final String EMAIL_MESSAGE = "Usa tu correo institucional";
    private static final String PASSWORD_MESSAGE =
            "La contraseña debe tener al menos 8 caracteres, una letra y un número";

    private static ValidatorFactory factory;
    private static Validator validator;

    @BeforeAll
    static void init() {
        Locale.setDefault(Locale.forLanguageTag("es-CO"));
        factory = Validation.buildDefaultValidatorFactory();
        validator = factory.getValidator();
    }

    @AfterAll
    static void close() {
        factory.close();
    }

    private static List<String> messages(RegisterRequest request) {
        return validator.validate(request).stream()
                .map(v -> v.getPropertyPath() + ": " + v.getMessage()).sorted().toList();
    }

    @Test
    void acceptsTheHappyPathOfScenario1() {
        assertThat(messages(new RegisterRequest("Ana", "ana@institucion.edu", "Clave2024"))).isEmpty();
    }

    @Test
    void acceptsUppercaseAndSurroundingSpacesInTheEmail() {
        assertThat(messages(new RegisterRequest("Ana", " Ana@INSTITUCION.edu ", "Clave2024"))).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"ana@gmail.com", "ana@institucion.edu.co", "ana@sub.institucion.edu", "@institucion.edu",
            "ana@@institucion.edu", "a na@institucion.edu", "ana@institucion.edux", "institucion.edu"})
    void rejectsNonInstitutionalEmailsWithTheScenario3Message(String email) {
        assertThat(messages(new RegisterRequest("Ana", email, "Clave2024")))
                .containsExactly("email: " + EMAIL_MESSAGE);
    }

    @ParameterizedTest
    @ValueSource(strings = {"abc123", "abcdefgh", "12345678", "Clave 12", "abc1234"})
    void rejectsWeakPasswordsWithTheScenario4Message(String password) {
        List<String> found = messages(new RegisterRequest("Ana", "ana@institucion.edu", password));
        if ("Clave 12".equals(password)) {
            assertThat(found).isEmpty(); // espacios permitidos: letra y numero presentes
        } else {
            assertThat(found).containsExactly("password: " + PASSWORD_MESSAGE);
        }
    }

    @Test
    void rejectsPasswordsOver72BytesInsteadOfLettingBCryptTruncateThem() {
        String ascii73 = "a1" + "x".repeat(71);
        String multibyte = "a1" + "ñ".repeat(36); // 38 caracteres pero 74 bytes
        assertThat(messages(new RegisterRequest("Ana", "ana@institucion.edu", ascii73)))
                .containsExactly("password: " + PASSWORD_MESSAGE);
        assertThat(messages(new RegisterRequest("Ana", "ana@institucion.edu", multibyte)))
                .containsExactly("password: " + PASSWORD_MESSAGE);
        assertThat(messages(new RegisterRequest("Ana", "ana@institucion.edu", "a1" + "x".repeat(70)))).isEmpty();
    }

    @Test
    void requiresAllFieldsWithoutRepeatingMessages() {
        assertThat(messages(new RegisterRequest(null, null, null))).containsExactly(
                "email: Este campo es obligatorio", "fullName: Este campo es obligatorio",
                "password: Este campo es obligatorio");
        assertThat(messages(new RegisterRequest("  ", "", " "))).containsExactly(
                "email: Este campo es obligatorio", "fullName: Este campo es obligatorio",
                "password: Este campo es obligatorio");
    }

    @Test
    void limitsTheLengthOfNameAndEmailToTheColumns() {
        assertThat(messages(new RegisterRequest("n".repeat(121), ("e".repeat(140)) + "@institucion.edu", "Clave2024")))
                .containsExactly("email: No puede superar 150 caracteres",
                        "fullName: No puede superar 120 caracteres");
    }

    @Test
    void toStringHidesThePasswordAndTheEmail() {
        assertThat(new RegisterRequest("Ana", "ana@institucion.edu", "Clave2024").toString())
                .doesNotContain("Clave2024").doesNotContain("ana@institucion.edu");
    }
}
