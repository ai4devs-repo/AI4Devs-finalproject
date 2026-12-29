package co.prestalab.catalog.entity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import co.prestalab.catalog.domain.EquipmentStatus;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

/** PLAB-52: invariantes de {@link Equipment} que repiten los CHECK de V3 y las reglas de forma de HU-02a y HU-05d. */
class EquipmentTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-11-03T15:00:00Z"), ZoneId.of("America/Bogota"));

    private static Category category(long id, String name) {
        Category category = new Category();
        ReflectionTestUtils.setField(category, "id", id);
        ReflectionTestUtils.setField(category, "name", name);
        return category;
    }

    private static Equipment laptop() {
        return Equipment.create("LAB-001", "Portátil Lenovo", null, category(1L, "Cómputo"), 5,
                EquipmentStatus.DISPONIBLE);
    }

    @Test
    void createKeepsTheDataTrimmedAndTheCategoryId() {
        Equipment equipment = Equipment.create("  LAB-001 ", " Portátil Lenovo  ", "   ", category(7L, "Cómputo"), 5,
                EquipmentStatus.DISPONIBLE);

        assertThat(equipment.getInventoryCode()).isEqualTo("LAB-001");
        assertThat(equipment.getName()).isEqualTo("Portátil Lenovo");
        assertThat(equipment.getDescription()).isNull();
        assertThat(equipment.getCategoryId()).isEqualTo(7L);
        assertThat(equipment.getCategory().getName()).isEqualTo("Cómputo");
        assertThat(equipment.getTotalUnits()).isEqualTo(5);
        assertThat(equipment.getStatus()).isEqualTo(EquipmentStatus.DISPONIBLE);
        assertThat(equipment.isActive()).isTrue();
        assertThat(equipment.isRequestable()).isTrue();
    }

    @Test
    void unitsMustBeAtLeastOneWhenCreatingOrEditing() {
        assertThatThrownBy(() -> Equipment.create("LAB-001", "Portátil", null, category(1L, "Cómputo"), 0,
                EquipmentStatus.DISPONIBLE))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("totalUnits");

        Equipment equipment = laptop();
        assertThatThrownBy(() -> equipment.update("LAB-001", "Portátil", null, category(1L, "Cómputo"), 0,
                EquipmentStatus.DISPONIBLE))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("totalUnits");
        assertThat(equipment.getTotalUnits()).isEqualTo(5);
    }

    @Test
    void rejectsMissingOrTooLongData() {
        Category computo = category(1L, "Cómputo");
        assertThatThrownBy(() -> Equipment.create(" ", "Portátil", null, computo, 1, EquipmentStatus.DISPONIBLE))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("inventoryCode");
        assertThatThrownBy(() -> Equipment.create("LAB-001", null, null, computo, 1, EquipmentStatus.DISPONIBLE))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("name");
        assertThatThrownBy(() -> Equipment.create("LAB-001", "Portátil", null, null, 1, EquipmentStatus.DISPONIBLE))
                .isInstanceOf(NullPointerException.class).hasMessageContaining("category");
        assertThatThrownBy(() -> Equipment.create("LAB-001", "Portátil", null, computo, 1, null))
                .isInstanceOf(NullPointerException.class).hasMessageContaining("status");
        assertThatThrownBy(() -> Equipment.create("X".repeat(31), "Portátil", null, computo, 1,
                EquipmentStatus.DISPONIBLE))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("inventoryCode");
        assertThatThrownBy(() -> Equipment.create("LAB-001", "Portátil", "d".repeat(501), computo, 1,
                EquipmentStatus.DISPONIBLE))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("description");
        // Limites exactos de las columnas: VARCHAR cuenta caracteres, tambien los que ocupan dos unidades UTF-16.
        assertThat(Equipment.create("X".repeat(30), "📷".repeat(120), null, computo, 1,
                EquipmentStatus.DISPONIBLE).getName()).hasSize(240);
    }

    @Test
    void cannotUseARetiredCategory() {
        Category retired = category(3L, "Laboratorio");
        retired.softDelete(CLOCK);

        assertThatThrownBy(() -> Equipment.create("LAB-001", "Osciloscopio", null, retired, 1,
                EquipmentStatus.DISPONIBLE))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("category");
    }

    @Test
    void updateReplacesTheEditableData() {
        Equipment equipment = laptop();

        equipment.update("AV-010", "Cámara Canon EOS R10", "Con lente 18-45 mm", category(2L, "Audiovisual"), 3,
                EquipmentStatus.MANTENIMIENTO);

        assertThat(equipment.getInventoryCode()).isEqualTo("AV-010");
        assertThat(equipment.getName()).isEqualTo("Cámara Canon EOS R10");
        assertThat(equipment.getDescription()).isEqualTo("Con lente 18-45 mm");
        assertThat(equipment.getCategoryId()).isEqualTo(2L);
        assertThat(equipment.getTotalUnits()).isEqualTo(3);
        assertThat(equipment.getStatus()).isEqualTo(EquipmentStatus.MANTENIMIENTO);
        // MANTENIMIENTO: sigue activo, pero no admite nuevas solicitudes (RN-02a.4).
        assertThat(equipment.isActive()).isTrue();
        assertThat(equipment.isRequestable()).isFalse();
    }

    @Test
    void decreaseByDamageOrLossCanReachZeroButNeverNegative() {
        Equipment equipment = laptop();

        equipment.decreaseTotalUnits(4);
        assertThat(equipment.getTotalUnits()).isEqualTo(1);
        equipment.decreaseTotalUnits(1);
        assertThat(equipment.getTotalUnits()).isZero();

        assertThatThrownBy(() -> equipment.decreaseTotalUnits(1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> laptop().decreaseTotalUnits(0)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void softDeleteRetiresWithTheApplicationClockAndBlocksEditing() {
        Equipment equipment = laptop();

        equipment.softDelete(CLOCK);
        equipment.softDelete(Clock.offset(CLOCK, java.time.Duration.ofDays(1)));

        assertThat(equipment.getDeletedAt()).isEqualTo(LocalDateTime.of(2026, 11, 3, 10, 0));
        assertThat(equipment.isActive()).isFalse();
        assertThat(equipment.isRequestable()).isFalse();
        assertThatThrownBy(() -> equipment.update("LAB-001", "Portátil", null, category(1L, "Cómputo"), 5,
                EquipmentStatus.DISPONIBLE))
                .isInstanceOf(IllegalStateException.class);
        // La devolucion con danos de un prestamo activo sigue pudiendo descontar unidades (HU-05d).
        equipment.decreaseTotalUnits(2);
        assertThat(equipment.getTotalUnits()).isEqualTo(3);
    }
}
