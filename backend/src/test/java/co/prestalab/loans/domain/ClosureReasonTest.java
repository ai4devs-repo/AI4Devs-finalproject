package co.prestalab.loans.domain;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** Texto visible del cierre (RN-04.7): la nota si existe y, si no, el texto fijo del motivo. */
class ClosureReasonTest {

    @Test
    void systemReasonsShowTheirFixedText() {
        assertThat(ClosureReason.NO_RECOGIDO.visibleNote(null)).isEqualTo("No recogido");
        assertThat(ClosureReason.SIN_RESOLVER_A_TIEMPO.visibleNote(null)).isEqualTo("Sin resolver a tiempo");
        assertThat(ClosureReason.EQUIPO_DADO_DE_BAJA.visibleNote(null)).isEqualTo("Equipo dado de baja");
    }

    @Test
    void aCancellationWithoutNoteShowsTheDefaultAndWithNoteShowsIt() {
        assertThat(ClosureReason.CANCELACION_USUARIO.visibleNote(null)).isEqualTo("Cancelado por usuario");
        assertThat(ClosureReason.CANCELACION_USUARIO.visibleNote("  ")).isEqualTo("Cancelado por usuario");
        assertThat(ClosureReason.CANCELACION_USUARIO.visibleNote("Ya no lo necesito")).isEqualTo("Ya no lo necesito");
    }

    @Test
    void aManualRejectionShowsTheNoteOfTheStaff() {
        assertThat(ClosureReason.RECHAZO_MANUAL.visibleNote("Equipo reservado para examen"))
                .isEqualTo("Equipo reservado para examen");
        assertThat(ClosureReason.RECHAZO_MANUAL.visibleNote(null)).isNull();
    }
}
