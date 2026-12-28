package co.prestalab.loans.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;

/** A-5: hasta PLAB-57 no hay prestamos, asi que nada esta comprometido. */
class EquipmentUsageServiceImplTest {

    private final EquipmentUsageServiceImpl service = new EquipmentUsageServiceImpl();

    @Test
    void aSingleEquipmentHasNoCommittedUnits() {
        assertThat(service.committedUnits(7L)).isZero();
    }

    @Test
    void everyRequestedIdGetsAZeroEntry() {
        assertThat(service.committedUnits(List.of(1L, 2L, 3L))).containsOnlyKeys(1L, 2L, 3L)
                .containsValues(0, 0, 0);
    }

    @Test
    void anEmptyRequestGetsAnEmptyMap() {
        assertThat(service.committedUnits(List.of())).isEmpty();
    }
}
