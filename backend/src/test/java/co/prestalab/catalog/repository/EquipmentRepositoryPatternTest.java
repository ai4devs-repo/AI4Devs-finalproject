package co.prestalab.catalog.repository;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** PLAB-52: el patron de busqueda escapa los comodines del texto del usuario (se buscan literalmente). */
class EquipmentRepositoryPatternTest {

    @Test
    void blankTextMeansNoNameFilter() {
        assertThat(EquipmentRepository.containsPattern(null)).isNull();
        assertThat(EquipmentRepository.containsPattern("   ")).isNull();
    }

    @Test
    void wrapsTheTrimmedTextAsContains() {
        assertThat(EquipmentRepository.containsPattern("  cámara ")).isEqualTo("%cámara%");
    }

    @Test
    void escapesWildcardsAndTheEscapeCharacter() {
        assertThat(EquipmentRepository.containsPattern("100%_a!b")).isEqualTo("%100!%!_a!!b%");
    }
}
