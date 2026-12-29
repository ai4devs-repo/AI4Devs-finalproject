package co.prestalab.loans.dto;

import static org.assertj.core.api.Assertions.assertThat;

import co.prestalab.loans.domain.ReturnCondition;
import java.util.List;
import java.util.Locale;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.validation.beanvalidation.LocalValidatorFactoryBean;

/** HU-05c escenarios 3 y 3b: textos exactos y campo de cada error de la devolucion. */
class LoanReturnRequestValidationTest {

    private static LocalValidatorFactoryBean validator;

    @BeforeAll
    static void setUp() {
        Locale.setDefault(Locale.forLanguageTag("es-CO"));
        validator = new LocalValidatorFactoryBean();
        validator.afterPropertiesSet();
    }

    private static LoanReturnRequest request(LoanReturnLineRequest... lines) {
        return new LoanReturnRequest(List.of(new LoanReturnItemRequest(12L, List.of(lines))));
    }

    private static List<String> messages(LoanReturnRequest request) {
        return validator.validate(request).stream().map(v -> v.getPropertyPath() + ": " + v.getMessage()).sorted()
                .toList();
    }

    @Test
    void aValidReturnHasNoErrors() {
        assertThat(messages(request(new LoanReturnLineRequest(ReturnCondition.BUENO, 1, null),
                new LoanReturnLineRequest(ReturnCondition.CON_DESPERFECTOS, 1, "Rayón en la carcasa")))).isEmpty();
    }

    @Test
    void aLineWithDefectsWithoutNotesNeedsThem() {
        assertThat(messages(request(new LoanReturnLineRequest(ReturnCondition.CON_DESPERFECTOS, 1, null))))
                .containsExactly("items[0].lines[0].notes: La observación es obligatoria");
    }

    @Test
    void blankNotesAreTheSameAsNoNotes() {
        assertThat(messages(request(new LoanReturnLineRequest(ReturnCondition.CON_DESPERFECTOS, 1, "   "))))
                .containsExactly("items[0].lines[0].notes: La observación es obligatoria");
    }

    @Test
    void aGoodLineDoesNotNeedNotes() {
        assertThat(messages(request(new LoanReturnLineRequest(ReturnCondition.BUENO, 2, "  ")))).isEmpty();
    }

    @Test
    void quantityAndConditionAreRequiredAndQuantityIsAtLeastOne() {
        assertThat(messages(request(new LoanReturnLineRequest(null, null, null)))).containsExactly(
                "items[0].lines[0].condition: Este campo es obligatorio",
                "items[0].lines[0].quantity: Este campo es obligatorio");
        assertThat(messages(request(new LoanReturnLineRequest(ReturnCondition.BUENO, 0, null))))
                .containsExactly("items[0].lines[0].quantity: La cantidad debe ser al menos 1");
    }

    @Test
    void notesAreLimitedTo500Characters() {
        assertThat(messages(request(new LoanReturnLineRequest(ReturnCondition.BUENO, 1, "x".repeat(501)))))
                .containsExactly("items[0].lines[0].notes: No puede superar 500 caracteres");
        assertThat(messages(request(new LoanReturnLineRequest(ReturnCondition.BUENO, 1, "x".repeat(500))))).isEmpty();
    }

    @Test
    void itemsEquipmentAndLinesAreRequired() {
        assertThat(messages(new LoanReturnRequest(List.of()))).containsExactly("items: Este campo es obligatorio");
        assertThat(messages(new LoanReturnRequest(List.of(new LoanReturnItemRequest(null, List.of())))))
                .containsExactly("items[0].equipmentId: Este campo es obligatorio",
                        "items[0].lines: Este campo es obligatorio");
    }
}
