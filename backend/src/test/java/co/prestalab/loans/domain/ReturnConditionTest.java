package co.prestalab.loans.domain;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/**
 * Estados de devolucion de HU-05c (A-10, P-E2-6): en Java solo BUENO y CON_DESPERFECTOS hasta PLAB-22, aunque la
 * columna de V5 admite ya DANADO y PERDIDO.
 */
class ReturnConditionTest {

    @Test
    void onlyTheTwoConditionsOfHu05cExistUntilPlab22() {
        assertThat(ReturnCondition.values()).extracting(Enum::name).containsExactly("BUENO", "CON_DESPERFECTOS");
    }

    @Test
    void notesAreRequiredOutsideBueno() {
        assertThat(ReturnCondition.BUENO.requiresNotes()).isFalse();
        assertThat(ReturnCondition.CON_DESPERFECTOS.requiresNotes()).isTrue();
    }
}
