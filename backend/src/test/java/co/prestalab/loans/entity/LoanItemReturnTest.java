package co.prestalab.loans.entity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import co.prestalab.loans.domain.ReturnCondition;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

/**
 * Invariantes de una sola fila de {@link LoanItemReturn}: las mismas que los {@code CHECK} de V5, para fallar antes de
 * llegar a MySQL (la prueba contra la base esta en LoanItemReturnsMigrationIT).
 */
class LoanItemReturnTest {

    private static final LocalDate D = LocalDate.of(2031, 3, 10);

    private final LoanItem item = LoanItem.of(Loan.request(10L, D, D), 30L, 2);

    @Test
    void buenoAllowsNoNotesAndStoresBlankAsNull() {
        LoanItemReturn withoutNotes = LoanItemReturn.of(item, ReturnCondition.BUENO, 2, null);
        assertThat(withoutNotes.getCondition()).isEqualTo(ReturnCondition.BUENO);
        assertThat(withoutNotes.getQuantity()).isEqualTo(2);
        assertThat(withoutNotes.getNotes()).isNull();
        assertThat(withoutNotes.getLoanItem()).isSameAs(item);

        assertThat(LoanItemReturn.of(item, ReturnCondition.BUENO, 1, "  \t ").getNotes()).isNull();
        assertThat(LoanItemReturn.of(item, ReturnCondition.BUENO, 1, " Sin novedad ").getNotes())
                .isEqualTo("Sin novedad");
    }

    @Test
    void conDesperfectosRequiresNotesAndStoresThemStripped() {
        assertThat(LoanItemReturn.of(item, ReturnCondition.CON_DESPERFECTOS, 1, "  Rayón en la carcasa  ").getNotes())
                .isEqualTo("Rayón en la carcasa");

        assertThatThrownBy(() -> LoanItemReturn.of(item, ReturnCondition.CON_DESPERFECTOS, 1, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> LoanItemReturn.of(item, ReturnCondition.CON_DESPERFECTOS, 1, "   "))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void quantityIsAtLeastOneAndNotesAtMost500Characters() {
        assertThatThrownBy(() -> LoanItemReturn.of(item, ReturnCondition.BUENO, 0, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(LoanItemReturn.of(item, ReturnCondition.CON_DESPERFECTOS, 1, "ñ".repeat(500)).getNotes())
                .hasSize(500);
        assertThatThrownBy(() -> LoanItemReturn.of(item, ReturnCondition.CON_DESPERFECTOS, 1, "x".repeat(501)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void itemAndConditionAreRequired() {
        assertThatThrownBy(() -> LoanItemReturn.of(null, ReturnCondition.BUENO, 1, null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> LoanItemReturn.of(item, null, 1, null)).isInstanceOf(NullPointerException.class);
    }
}
