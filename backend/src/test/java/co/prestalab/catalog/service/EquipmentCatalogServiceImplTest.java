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
    void summariesOfNothingDoNotHitTheDatabase() {
        assertThat(service.findSummaries(List.of())).isEmpty();

        verifyNoInteractions(equipment);
    }
}
