package co.prestalab.catalog.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import co.prestalab.catalog.api.EquipmentSnapshot;
import co.prestalab.catalog.api.EquipmentSummaryView;
import co.prestalab.catalog.domain.EquipmentStatus;
import co.prestalab.catalog.entity.Category;
import co.prestalab.catalog.entity.Equipment;
import co.prestalab.catalog.repository.EquipmentRepository;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.BeanUtils;
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(MockitoExtension.class)
class EquipmentCatalogServiceImplTest {

    @Mock
    private EquipmentRepository equipment;

    private EquipmentCatalogServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new EquipmentCatalogServiceImpl(equipment);
    }

    private static Equipment stored(long id, String code, int units, EquipmentStatus status) {
        Category category = BeanUtils.instantiateClass(Category.class);
        ReflectionTestUtils.setField(category, "id", 2L);
        Equipment item = Equipment.create(code, "Equipo " + id, null, category, units, status);
        ReflectionTestUtils.setField(item, "id", id);
        return item;
    }

    @Test
    void lockForShareReturnsSnapshotsInTheOrderOfTheQueryAndMarksMaintenanceAsNotRequestable() {
        when(equipment.findActiveByIdInForShare(Set.of(5L, 9L))).thenReturn(List.of(
                stored(5, "A-5", 3, EquipmentStatus.DISPONIBLE), stored(9, "A-9", 1, EquipmentStatus.MANTENIMIENTO)));

        List<EquipmentSnapshot> locked = service.lockForShare(List.of(9L, 5L, 9L));

        assertThat(locked).containsExactly(new EquipmentSnapshot(5L, "A-5", "Equipo 5", 3, true),
                new EquipmentSnapshot(9L, "A-9", "Equipo 9", 1, false));
    }

    @Test
    void lockForUpdateUsesTheExclusiveQuery() {
        when(equipment.findActiveByIdInForUpdate(Set.of(5L))).thenReturn(List.of(stored(5, "A-5", 3,
                EquipmentStatus.DISPONIBLE)));

        assertThat(service.lockForUpdate(List.of(5L))).hasSize(1);
        verify(equipment).findActiveByIdInForUpdate(Set.of(5L));
    }

    @Test
    void lockingNothingDoesNotHitTheDatabase() {
        assertThat(service.lockForShare(List.of())).isEmpty();
        assertThat(service.lockForUpdate(List.of())).isEmpty();

        verifyNoInteractions(equipment);
    }

    @Test
    void summariesIncludeRetiredEquipmentBecauseLoansStillReferenceThem() {
        Equipment retired = stored(5, "A-5", 3, EquipmentStatus.DISPONIBLE);
        retired.softDelete(java.time.Clock.systemUTC());
        when(equipment.findAllByIdIncludingRetired(Set.of(5L))).thenReturn(List.of(retired));

        Map<Long, EquipmentSummaryView> summaries = service.findSummaries(List.of(5L));

        assertThat(summaries).containsEntry(5L, new EquipmentSummaryView(5L, "A-5", "Equipo 5"));
    }

    @Test
    void decreaseSubtractsFromTheTotalOfEachEquipmentAndReturnsTheResultingTotals() {
        Equipment five = stored(5, "A-5", 5, EquipmentStatus.DISPONIBLE);
        Equipment nine = stored(9, "A-9", 2, EquipmentStatus.MANTENIMIENTO);
        when(equipment.findAllByIdInForUpdateIncludingRetired(Set.of(5L, 9L))).thenReturn(List.of(five, nine));

        Map<Long, Integer> totals = service.decreaseTotalUnits(Map.of(5L, 2, 9L, 2));

        assertThat(totals).containsEntry(5L, 3).containsEntry(9L, 0);
        assertThat(five.getTotalUnits()).isEqualTo(3);
        assertThat(nine.getTotalUnits()).isZero();
    }

    @Test
    void decreaseIncludesRetiredEquipmentAndCapsAtZeroInsteadOfFailing() {
        Equipment retired = stored(5, "A-5", 1, EquipmentStatus.DISPONIBLE);
        retired.softDelete(java.time.Clock.systemUTC());
        when(equipment.findAllByIdInForUpdateIncludingRetired(Set.of(5L))).thenReturn(List.of(retired));

        Map<Long, Integer> totals = service.decreaseTotalUnits(Map.of(5L, 3));

        assertThat(totals).containsEntry(5L, 0);
    }

    @Test
    void decreaseOfNothingDoesNotHitTheDatabase() {
        assertThat(service.decreaseTotalUnits(Map.of())).isEmpty();

        verifyNoInteractions(equipment);
    }

    @Test
    void summariesOfNothingDoNotHitTheDatabase() {
        assertThat(service.findSummaries(List.of())).isEmpty();

        verifyNoInteractions(equipment);
    }

    @Test
    void idsByInventoryCodeIncludeRetiredEquipmentAndLeaveOutUnknownCodes() {
        Equipment retired = stored(7, "DEMO-CMP-003", 2, EquipmentStatus.DISPONIBLE);
        when(equipment.findAllByInventoryCodeIn(Set.of("DEMO-CMP-003", "DEMO-AV-001", "NO-EXISTE")))
                .thenReturn(List.of(retired, stored(3, "DEMO-AV-001", 2, EquipmentStatus.DISPONIBLE)));

        Map<String, Long> ids = service.findIdsByInventoryCodes(List.of("DEMO-CMP-003", "DEMO-AV-001", "NO-EXISTE"));

        assertThat(ids).containsOnlyKeys("DEMO-CMP-003", "DEMO-AV-001").containsEntry("DEMO-CMP-003", 7L);
    }

    @Test
    void idsOfNoCodesDoNotHitTheDatabase() {
        assertThat(service.findIdsByInventoryCodes(List.of())).isEmpty();
        assertThat(service.findIdsByInventoryCodes(null)).isEmpty();
        assertThat(service.findIdsByInventoryCodes(java.util.Arrays.asList((String) null))).isEmpty();

        verifyNoInteractions(equipment);
    }
}
