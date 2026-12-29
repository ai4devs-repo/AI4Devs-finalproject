package co.prestalab.catalog.mapper;

import static org.assertj.core.api.Assertions.assertThat;

import co.prestalab.catalog.domain.EquipmentStatus;
import co.prestalab.catalog.dto.EquipmentAvailabilityResponse;
import co.prestalab.catalog.dto.EquipmentResponse;
import co.prestalab.catalog.entity.Category;
import co.prestalab.catalog.entity.Equipment;
import co.prestalab.shared.mapper.TimeMapper;
import java.time.LocalDateTime;
import java.time.ZoneId;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

class EquipmentMapperTest {

    private final EquipmentMapper mapper = new EquipmentMapperImpl(new TimeMapper(ZoneId.of("America/Bogota")));

    @Test
    void mapsTheEquipmentWithCategoryNameCommittedUnitsAndBogotaOffset() {
        Category category = org.springframework.beans.BeanUtils.instantiateClass(Category.class);
        ReflectionTestUtils.setField(category, "id", 2L);
        ReflectionTestUtils.setField(category, "name", "Cómputo");
        Equipment equipment = Equipment.create("LAB-001", "Portátil Lenovo", null, category, 5,
                EquipmentStatus.MANTENIMIENTO);
        ReflectionTestUtils.setField(equipment, "id", 7L);
        ReflectionTestUtils.setField(equipment, "version", 3L);
        ReflectionTestUtils.setField(equipment, "createdAt", LocalDateTime.of(2026, 11, 10, 9, 5));

        EquipmentResponse response = mapper.toResponse(equipment, 3);

        assertThat(response.id()).isEqualTo(7L);
        assertThat(response.inventoryCode()).isEqualTo("LAB-001");
        assertThat(response.name()).isEqualTo("Portátil Lenovo");
        assertThat(response.description()).isNull();
        assertThat(response.categoryId()).isEqualTo(2L);
        assertThat(response.categoryName()).isEqualTo("Cómputo");
        assertThat(response.totalUnits()).isEqualTo(5);
        assertThat(response.committedUnits()).isEqualTo(3);
        assertThat(response.status()).isEqualTo(EquipmentStatus.MANTENIMIENTO);
        assertThat(response.version()).isEqualTo(3L);
        assertThat(response.createdAt()).hasToString("2026-11-10T09:05-05:00");
    }

    @Test
    void mapsTheAvailabilityViewWithoutVersionOrTotals() {
        Category category = org.springframework.beans.BeanUtils.instantiateClass(Category.class);
        ReflectionTestUtils.setField(category, "id", 2L);
        ReflectionTestUtils.setField(category, "name", "Audiovisual");
        Equipment equipment = Equipment.create("CAM-001", "Cámara Canon EOS R10", "Con lente", category, 3,
                EquipmentStatus.DISPONIBLE);
        ReflectionTestUtils.setField(equipment, "id", 7L);

        EquipmentAvailabilityResponse response = mapper.toAvailability(equipment, 2);

        assertThat(response).isEqualTo(new EquipmentAvailabilityResponse(7L, "CAM-001", "Cámara Canon EOS R10",
                "Con lente", 2L, "Audiovisual", 3, EquipmentStatus.DISPONIBLE, 2));
    }
}
