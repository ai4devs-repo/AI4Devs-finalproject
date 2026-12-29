package co.prestalab.loans.domain;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** Estados de devolucion de HU-05c y HU-05d (RN-05d.1, RN-05d.2): los cuatro de la columna de V5. */
class ReturnConditionTest {

    @Test
    void allFourConditionsExistInTheOrderOfTheDatabaseEnum() {
        assertThat(ReturnCondition.values()).extracting(Enum::name)
                .containsExactly("BUENO", "CON_DESPERFECTOS", "DANADO", "PERDIDO");
    }

    @Test
    void notesAreRequiredOutsideBueno() {
        assertThat(ReturnCondition.BUENO.requiresNotes()).isFalse();
        assertThat(ReturnCondition.CON_DESPERFECTOS.requiresNotes()).isTrue();
        assertThat(ReturnCondition.DANADO.requiresNotes()).isTrue();
        assertThat(ReturnCondition.PERDIDO.requiresNotes()).isTrue();
    }

    @Test
    void onlyDamagedAndLostReduceTheInventory() {
        assertThat(ReturnCondition.BUENO.reducesInventory()).isFalse();
        assertThat(ReturnCondition.CON_DESPERFECTOS.reducesInventory()).isFalse();
        assertThat(ReturnCondition.DANADO.reducesInventory()).isTrue();
        assertThat(ReturnCondition.PERDIDO.reducesInventory()).isTrue();
    }
}
