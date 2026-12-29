package co.prestalab.catalog.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import co.prestalab.catalog.api.EquipmentUsageService;
import co.prestalab.catalog.domain.EquipmentStatus;
import co.prestalab.catalog.dto.EquipmentAvailabilityRequest;
import co.prestalab.catalog.dto.EquipmentAvailabilityResponse;
import co.prestalab.catalog.dto.EquipmentRequest;
import co.prestalab.catalog.dto.EquipmentResponse;
import co.prestalab.catalog.dto.EquipmentSearchRequest;
import co.prestalab.catalog.entity.Category;
import co.prestalab.catalog.entity.Equipment;
import co.prestalab.catalog.exception.CommittedUnitsException;
import co.prestalab.catalog.dto.EquipmentRetirementResponse;
import co.prestalab.catalog.exception.EquipmentHasActiveLoansException;
import co.prestalab.catalog.exception.EquipmentNotFoundException;
import co.prestalab.catalog.exception.InventoryCodeExistsException;
import co.prestalab.catalog.mapper.EquipmentMapperImpl;
import co.prestalab.catalog.repository.CategoryRepository;
import co.prestalab.catalog.repository.EquipmentRepository;
import co.prestalab.shared.dto.PageResponse;
import co.prestalab.shared.exception.ConcurrentModificationException;
import co.prestalab.shared.exception.ErrorCode;
import co.prestalab.shared.exception.FieldErrorDetail;
import co.prestalab.shared.exception.ValidationException;
import co.prestalab.shared.mapper.TimeMapper;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(MockitoExtension.class)
class EquipmentServiceTest {

    @Mock
    private EquipmentRepository equipment;
    @Mock
    private CategoryRepository categories;
    @Mock
    private EquipmentUsageService usage;

    private EquipmentService service;

    @BeforeEach
    void setUp() {
        service = new EquipmentService(equipment, categories, usage,
                new EquipmentMapperImpl(new TimeMapper(ZoneId.of("America/Bogota"))),
                java.time.Clock.fixed(LocalDateTime.of(2026, 11, 15, 9, 0).atZone(ZoneId.of("America/Bogota"))
                        .toInstant(), ZoneId.of("America/Bogota")));
    }

    private static Category category(long id, String name) {
        Category category = org.springframework.beans.BeanUtils.instantiateClass(Category.class);
        ReflectionTestUtils.setField(category, "id", id);
        ReflectionTestUtils.setField(category, "name", name);
        return category;
    }

    private static Equipment stored(long id, String code, int units, long version) {
        Equipment item = Equipment.create(code, "Portátil Lenovo", null, category(2L, "Cómputo"), units,
                EquipmentStatus.DISPONIBLE);
        ReflectionTestUtils.setField(item, "id", id);
        ReflectionTestUtils.setField(item, "version", version);
        ReflectionTestUtils.setField(item, "createdAt", LocalDateTime.of(2026, 11, 1, 8, 0));
        return item;
    }

    private static EquipmentRequest request(String code, int units, Long version) {
        return new EquipmentRequest(code, "Portátil Lenovo", null, 2L, units, EquipmentStatus.DISPONIBLE, version);
    }

    private static DataIntegrityViolationException duplicateKey(String constraint) {
        SQLException sql = new SQLException("Duplicate entry 'LAB-001' for key '" + constraint + "'", "23000", 1062);
        return new DataIntegrityViolationException("could not execute statement",
                new ConstraintViolationException("could not execute statement", sql, constraint));
    }

    // ---------------------------------------------------------------- create

    @Test
    void createsAnEquipmentWithTrimmedCodeAndZeroCommittedUnits() {
        when(categories.findByIdAndDeletedAtIsNull(2L)).thenReturn(Optional.of(category(2L, "Cómputo")));
        when(equipment.existsByInventoryCode("LAB-001")).thenReturn(false);
        when(equipment.saveAndFlush(any(Equipment.class))).thenAnswer(call -> {
            Equipment saved = call.getArgument(0);
            ReflectionTestUtils.setField(saved, "id", 7L);
            ReflectionTestUtils.setField(saved, "createdAt", LocalDateTime.of(2026, 11, 1, 8, 0));
            return saved;
        });

        EquipmentResponse response = service.create(request("  LAB-001 ", 5, null));

        ArgumentCaptor<Equipment> saved = ArgumentCaptor.forClass(Equipment.class);
        verify(equipment).saveAndFlush(saved.capture());
        assertThat(saved.getValue().getInventoryCode()).isEqualTo("LAB-001");
        assertThat(response.id()).isEqualTo(7L);
        assertThat(response.totalUnits()).isEqualTo(5);
        assertThat(response.committedUnits()).isZero();
        assertThat(response.categoryName()).isEqualTo("Cómputo");
        assertThat(response.status()).isEqualTo(EquipmentStatus.DISPONIBLE);
    }

    @Test
    void createRejectsAnExistingCodeBeforeInserting() {
        when(categories.findByIdAndDeletedAtIsNull(2L)).thenReturn(Optional.of(category(2L, "Cómputo")));
        when(equipment.existsByInventoryCode("LAB-001")).thenReturn(true);

        assertThatThrownBy(() -> service.create(request("LAB-001", 5, null)))
                .isInstanceOf(InventoryCodeExistsException.class)
                .hasMessage("El código de inventario ya existe");
        verify(equipment, never()).saveAndFlush(any());
    }

    @Test
    void createTranslatesTheUniqueViolationOfARacingInsert() {
        when(categories.findByIdAndDeletedAtIsNull(2L)).thenReturn(Optional.of(category(2L, "Cómputo")));
        when(equipment.existsByInventoryCode("LAB-001")).thenReturn(false);
        when(equipment.saveAndFlush(any(Equipment.class)))
                .thenThrow(duplicateKey("equipment.uk_equipment_inventory_code"));

        assertThatThrownBy(() -> service.create(request("LAB-001", 5, null)))
                .isInstanceOf(InventoryCodeExistsException.class)
                .hasMessage("El código de inventario ya existe");
    }

    @Test
    void createDoesNotHideOtherIntegrityViolations() {
        when(categories.findByIdAndDeletedAtIsNull(2L)).thenReturn(Optional.of(category(2L, "Cómputo")));
        when(equipment.saveAndFlush(any(Equipment.class))).thenThrow(duplicateKey("fk_equipment_category"));

        assertThatThrownBy(() -> service.create(request("LAB-001", 5, null)))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void createRejectsAMissingCategoryOnTheCategoryField() {
        when(categories.findByIdAndDeletedAtIsNull(2L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.create(request("LAB-001", 5, null)))
                .isInstanceOfSatisfying(ValidationException.class, ex -> {
                    assertThat(ex.getCode()).isEqualTo(ErrorCode.VALIDATION_ERROR);
                    assertThat(ex.getProperties().get("errors"))
                            .isEqualTo(List.of(new FieldErrorDetail("categoryId", "La categoría no existe")));
                });
        verifyNoInteractions(usage);
        verify(equipment, never()).saveAndFlush(any());
    }

    // ---------------------------------------------------------------- update

    @Test
    void updatesAnEquipmentAndReturnsTheNewDataWithItsCommittedUnits() {
        Equipment current = stored(7L, "LAB-001", 5, 4L);
        when(equipment.findActiveByIdForUpdate(7L)).thenReturn(Optional.of(current));
        when(categories.findByIdAndDeletedAtIsNull(2L)).thenReturn(Optional.of(category(2L, "Cómputo")));
        when(equipment.existsByInventoryCodeAndIdNot("LAB-002", 7L)).thenReturn(false);
        when(usage.committedUnits(7L)).thenReturn(2);
        when(equipment.saveAndFlush(current)).thenReturn(current);

        EquipmentResponse response = service.update(7L, new EquipmentRequest(" LAB-002 ", "Portátil nuevo", "Con maleta",
                2L, 8, EquipmentStatus.MANTENIMIENTO, 4L));

        assertThat(response.inventoryCode()).isEqualTo("LAB-002");
        assertThat(response.name()).isEqualTo("Portátil nuevo");
        assertThat(response.description()).isEqualTo("Con maleta");
        assertThat(response.totalUnits()).isEqualTo(8);
        assertThat(response.status()).isEqualTo(EquipmentStatus.MANTENIMIENTO);
        assertThat(response.committedUnits()).isEqualTo(2);
        verify(equipment).saveAndFlush(current);
    }

    @Test
    void updateRequiresTheVersion() {
        assertThatThrownBy(() -> service.update(7L, request("LAB-001", 5, null)))
                .isInstanceOfSatisfying(ValidationException.class, ex -> assertThat(ex.getProperties().get("errors"))
                        .isEqualTo(List.of(new FieldErrorDetail("version", "Este campo es obligatorio"))));
        verifyNoInteractions(equipment);
    }

    @Test
    void updateOfAMissingOrRetiredEquipmentIsNotFound() {
        when(equipment.findActiveByIdForUpdate(7L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.update(7L, request("LAB-001", 5, 0L)))
                .isInstanceOf(EquipmentNotFoundException.class).hasMessage("Equipo no encontrado");
    }

    @Test
    void updateWithAStaleVersionIsAConcurrentModification() {
        Equipment current = stored(7L, "LAB-001", 5, 4L);
        when(equipment.findActiveByIdForUpdate(7L)).thenReturn(Optional.of(current));

        assertThatThrownBy(() -> service.update(7L, request("LAB-001", 6, 3L)))
                .isInstanceOf(ConcurrentModificationException.class);
        assertThat(current.getTotalUnits()).isEqualTo(5);
        verify(equipment, never()).saveAndFlush(any());
    }

    @Test
    void updateRejectsReducingUnitsBelowTheCommittedOnes() {
        Equipment current = stored(7L, "LAB-001", 5, 0L);
        when(equipment.findActiveByIdForUpdate(7L)).thenReturn(Optional.of(current));
        when(categories.findByIdAndDeletedAtIsNull(2L)).thenReturn(Optional.of(category(2L, "Cómputo")));
        when(equipment.existsByInventoryCodeAndIdNot("LAB-001", 7L)).thenReturn(false);
        when(usage.committedUnits(7L)).thenReturn(3);

        assertThatThrownBy(() -> service.update(7L, request("LAB-001", 2, 0L)))
                .isInstanceOf(CommittedUnitsException.class).hasMessage("Hay 3 unidades comprometidas");
        assertThat(current.getTotalUnits()).isEqualTo(5);
        verify(equipment, never()).saveAndFlush(any());
    }

    @Test
    void updateAllowsReducingUnitsDownToTheCommittedOnes() {
        Equipment current = stored(7L, "LAB-001", 5, 0L);
        when(equipment.findActiveByIdForUpdate(7L)).thenReturn(Optional.of(current));
        when(categories.findByIdAndDeletedAtIsNull(2L)).thenReturn(Optional.of(category(2L, "Cómputo")));
        when(usage.committedUnits(7L)).thenReturn(3);
        when(equipment.saveAndFlush(current)).thenReturn(current);

        EquipmentResponse response = service.update(7L, request("LAB-001", 3, 0L));

        assertThat(response.totalUnits()).isEqualTo(3);
    }

    @Test
    void updateKeepingTheUnitsIsNotBlockedByCommittedUnitsAboveTheTotal() {
        // Tras una devolucion con danos el total puede quedar por debajo de lo comprometido; editar otros datos sigue permitido.
        Equipment current = stored(7L, "LAB-001", 2, 0L);
        when(equipment.findActiveByIdForUpdate(7L)).thenReturn(Optional.of(current));
        when(categories.findByIdAndDeletedAtIsNull(2L)).thenReturn(Optional.of(category(2L, "Cómputo")));
        when(usage.committedUnits(7L)).thenReturn(3);
        when(equipment.saveAndFlush(current)).thenReturn(current);

        assertThat(service.update(7L, request("LAB-001", 2, 0L)).totalUnits()).isEqualTo(2);
    }

    @Test
    void updateRejectsACodeUsedByAnotherEquipment() {
        Equipment current = stored(7L, "LAB-001", 5, 0L);
        when(equipment.findActiveByIdForUpdate(7L)).thenReturn(Optional.of(current));
        when(categories.findByIdAndDeletedAtIsNull(2L)).thenReturn(Optional.of(category(2L, "Cómputo")));
        when(equipment.existsByInventoryCodeAndIdNot("LAB-009", 7L)).thenReturn(true);

        assertThatThrownBy(() -> service.update(7L, request("LAB-009", 5, 0L)))
                .isInstanceOf(InventoryCodeExistsException.class);
        assertThat(current.getInventoryCode()).isEqualTo("LAB-001");
    }

    @Test
    void updateTranslatesTheUniqueViolationOfARacingEdit() {
        Equipment current = stored(7L, "LAB-001", 5, 0L);
        when(equipment.findActiveByIdForUpdate(7L)).thenReturn(Optional.of(current));
        when(categories.findByIdAndDeletedAtIsNull(2L)).thenReturn(Optional.of(category(2L, "Cómputo")));
        when(usage.committedUnits(7L)).thenReturn(0);
        when(equipment.saveAndFlush(current)).thenThrow(duplicateKey("equipment.uk_equipment_inventory_code"));

        assertThatThrownBy(() -> service.update(7L, request("LAB-009", 5, 0L)))
                .isInstanceOf(InventoryCodeExistsException.class);
    }

    @Test
    void updateRejectsAMissingCategory() {
        Equipment current = stored(7L, "LAB-001", 5, 0L);
        when(equipment.findActiveByIdForUpdate(7L)).thenReturn(Optional.of(current));
        when(categories.findByIdAndDeletedAtIsNull(2L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.update(7L, request("LAB-001", 5, 0L)))
                .isInstanceOf(ValidationException.class);
    }

    // ---------------------------------------------------------------- findById

    @Test
    void findByIdReturnsTheEquipmentWithCommittedUnits() {
        when(equipment.findWithCategoryByIdAndDeletedAtIsNull(7L)).thenReturn(Optional.of(stored(7L, "LAB-001", 5, 2L)));
        when(usage.committedUnits(7L)).thenReturn(3);

        EquipmentResponse response = service.findById(7L);

        assertThat(response.id()).isEqualTo(7L);
        assertThat(response.committedUnits()).isEqualTo(3);
        assertThat(response.version()).isEqualTo(2L);
    }

    @Test
    void findByIdOfAMissingOrRetiredEquipmentIsNotFound() {
        when(equipment.findWithCategoryByIdAndDeletedAtIsNull(7L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.findById(7L)).isInstanceOf(EquipmentNotFoundException.class);
        verifyNoInteractions(usage);
    }

    // ---------------------------------------------------------------- findInventory

    @Test
    void inventoryOrdersByNameThenIdByDefaultAndAsksForCommittedUnitsOnce() {
        Equipment first = stored(7L, "LAB-001", 5, 0L);
        Equipment second = stored(8L, "LAB-002", 2, 0L);
        when(equipment.searchActive(eq("%port!_il%"), eq(2L), eq(EquipmentStatus.DISPONIBLE), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(first, second), PageRequest.of(0, 20), 2));
        when(usage.committedUnits(List.of(7L, 8L))).thenReturn(Map.of(7L, 3));

        PageResponse<EquipmentResponse> page = service.findInventory(
                new EquipmentSearchRequest(" port_il ", 2L, EquipmentStatus.DISPONIBLE), PageRequest.of(0, 20));

        ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
        verify(equipment).searchActive(any(), any(), any(), pageable.capture());
        assertThat(pageable.getValue().getSort())
                .isEqualTo(Sort.by("name").and(Sort.by("id")));
        assertThat(page.totalElements()).isEqualTo(2);
        assertThat(page.content()).extracting(EquipmentResponse::id, EquipmentResponse::committedUnits)
                .containsExactly(org.assertj.core.groups.Tuple.tuple(7L, 3), org.assertj.core.groups.Tuple.tuple(8L, 0));
        verify(usage).committedUnits(List.of(7L, 8L));
    }

    @Test
    void inventoryHonoursAnAllowedSortKeepingTheIdAsTieBreaker() {
        when(equipment.searchActive(any(), any(), any(), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(), PageRequest.of(1, 5), 0));

        service.findInventory(new EquipmentSearchRequest(null, null, null),
                PageRequest.of(1, 5, Sort.by(Sort.Direction.DESC, "inventoryCode")));

        ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
        verify(equipment).searchActive(eq(null), eq(null), eq(null), pageable.capture());
        assertThat(pageable.getValue().getSort())
                .isEqualTo(Sort.by(Sort.Direction.DESC, "inventoryCode").and(Sort.by("id")));
        assertThat(pageable.getValue().getPageNumber()).isEqualTo(1);
        assertThat(pageable.getValue().getPageSize()).isEqualTo(5);
    }

    @Test
    void inventoryRejectsASortThatIsNotWhitelisted() {
        assertThatThrownBy(() -> service.findInventory(new EquipmentSearchRequest(null, null, null),
                PageRequest.of(0, 20, Sort.by("totalUnits"))))
                .isInstanceOf(ValidationException.class);
        verifyNoInteractions(equipment);
    }

    @Test
    void inventoryOfAnEmptyPageDoesNotCallLoans() {
        when(equipment.searchActive(any(), any(), any(), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(), PageRequest.of(0, 20), 0));

        PageResponse<EquipmentResponse> page = service.findInventory(new EquipmentSearchRequest(null, null, null),
                PageRequest.of(0, 20));

        assertThat(page.content()).isEmpty();
        verify(usage, never()).committedUnits(anyCollection());
    }

    // ---------------------------------------------------------------- searchAvailability

    private static final LocalDate FROM = LocalDate.of(2026, 11, 11);
    private static final LocalDate TO = LocalDate.of(2026, 11, 13);

    private static EquipmentAvailabilityRequest availabilityFilter(String q, Long categoryId) {
        return new EquipmentAvailabilityRequest(q, categoryId, FROM, TO);
    }

    private static Equipment inMaintenance(long id, int units) {
        Equipment item = Equipment.create("MNT-" + id, "Equipo en mantenimiento", null, category(2L, "Cómputo"), units,
                EquipmentStatus.MANTENIMIENTO);
        ReflectionTestUtils.setField(item, "id", id);
        return item;
    }

    @Test
    void availabilityIsTotalMinusRetainedAskedOnceForThePage() {
        Equipment first = stored(7L, "LAB-001", 3, 0L);
        Equipment second = stored(8L, "LAB-002", 5, 0L);
        when(equipment.searchActive(eq("%cámara%"), eq(2L), eq(null), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(first, second), PageRequest.of(0, 12), 2));
        when(usage.retainedUnits(List.of(7L, 8L), FROM, TO)).thenReturn(Map.of(7L, 1, 8L, 0));

        PageResponse<EquipmentAvailabilityResponse> page = service.searchAvailability(
                availabilityFilter(" cámara ", 2L), PageRequest.of(0, 12));

        assertThat(page.content()).extracting(EquipmentAvailabilityResponse::id,
                        EquipmentAvailabilityResponse::availableUnits, EquipmentAvailabilityResponse::status)
                .containsExactly(org.assertj.core.groups.Tuple.tuple(7L, 2, EquipmentStatus.DISPONIBLE),
                        org.assertj.core.groups.Tuple.tuple(8L, 5, EquipmentStatus.DISPONIBLE));
        assertThat(page.content().get(0).categoryName()).isEqualTo("Cómputo");
        verify(usage).retainedUnits(List.of(7L, 8L), FROM, TO);
    }

    @Test
    void availabilityNeverGoesNegative() {
        // Escenario 4b: el total bajo a 1 unidad y hay 2 retenidas.
        when(equipment.searchActive(any(), any(), any(), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(stored(7L, "LAB-001", 1, 0L)), PageRequest.of(0, 12), 1));
        when(usage.retainedUnits(List.of(7L), FROM, TO)).thenReturn(Map.of(7L, 2));

        PageResponse<EquipmentAvailabilityResponse> page = service.searchAvailability(
                availabilityFilter(null, null), PageRequest.of(0, 12));

        assertThat(page.content().get(0).availableUnits()).isZero();
    }

    @Test
    void anEquipmentWithoutRetentionsIsFullyAvailable() {
        when(equipment.searchActive(any(), any(), any(), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(stored(7L, "LAB-001", 5, 0L)), PageRequest.of(0, 12), 1));
        when(usage.retainedUnits(List.of(7L), FROM, TO)).thenReturn(Map.of());

        assertThat(service.searchAvailability(availabilityFilter(null, null), PageRequest.of(0, 12))
                .content().get(0).availableUnits()).isEqualTo(5);
    }

    @Test
    void anEquipmentInMaintenanceIsListedWithZeroUnitsAndItsLoansAreNotQueried() {
        Equipment available = stored(7L, "LAB-001", 4, 0L);
        when(equipment.searchActive(any(), any(), any(), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(inMaintenance(9L, 6), available), PageRequest.of(0, 12), 2));
        when(usage.retainedUnits(List.of(7L), FROM, TO)).thenReturn(Map.of(7L, 1));

        PageResponse<EquipmentAvailabilityResponse> page = service.searchAvailability(
                availabilityFilter(null, null), PageRequest.of(0, 12));

        assertThat(page.content()).extracting(EquipmentAvailabilityResponse::id,
                        EquipmentAvailabilityResponse::status, EquipmentAvailabilityResponse::availableUnits)
                .containsExactly(org.assertj.core.groups.Tuple.tuple(9L, EquipmentStatus.MANTENIMIENTO, 0),
                        org.assertj.core.groups.Tuple.tuple(7L, EquipmentStatus.DISPONIBLE, 3));
        verify(usage).retainedUnits(List.of(7L), FROM, TO);
    }

    @Test
    void aPageOnlyOfMaintenanceEquipmentDoesNotCallLoans() {
        when(equipment.searchActive(any(), any(), any(), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(inMaintenance(9L, 6)), PageRequest.of(0, 12), 1));

        service.searchAvailability(availabilityFilter(null, null), PageRequest.of(0, 12));

        verifyNoInteractions(usage);
    }

    @Test
    void availabilityOrdersByNameThenIdAndNeverFiltersByStatus() {
        when(equipment.searchActive(any(), any(), any(), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(), PageRequest.of(2, 12), 0));

        PageResponse<EquipmentAvailabilityResponse> page = service.searchAvailability(
                availabilityFilter(null, null), PageRequest.of(2, 12));

        ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
        verify(equipment).searchActive(eq(null), eq(null), eq(null), pageable.capture());
        assertThat(pageable.getValue().getSort()).isEqualTo(Sort.by("name").and(Sort.by("id")));
        assertThat(pageable.getValue().getPageNumber()).isEqualTo(2);
        assertThat(page.content()).isEmpty();
        verifyNoInteractions(usage);
    }

    @Test
    void availabilityHonoursTheNameSortInDescendingOrder() {
        when(equipment.searchActive(any(), any(), any(), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(), PageRequest.of(0, 12), 0));

        service.searchAvailability(availabilityFilter(null, null),
                PageRequest.of(0, 12, Sort.by(Sort.Direction.DESC, "name")));

        ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
        verify(equipment).searchActive(any(), any(), any(), pageable.capture());
        assertThat(pageable.getValue().getSort())
                .isEqualTo(Sort.by(Sort.Direction.DESC, "name").and(Sort.by("id")));
    }

    @Test
    void availabilityRejectsASortThatIsNotWhitelisted() {
        assertThatThrownBy(() -> service.searchAvailability(availabilityFilter(null, null),
                PageRequest.of(0, 12, Sort.by("inventoryCode")))).isInstanceOf(ValidationException.class);
        verifyNoInteractions(equipment, usage);
    }

    @Test
    void retireSoftDeletesAndRejectsPendingRequests() {
        Equipment item = stored(7L, "LAB-007", 3, 0L);
        when(usage.lockLoansForRetirement(7L)).thenReturn(List.of(41L, 43L));
        when(equipment.findActiveByIdForUpdate(7L)).thenReturn(Optional.of(item));
        when(usage.hasActiveLoans(7L)).thenReturn(false);
        when(usage.rejectPendingRequests(7L, 5L, List.of(41L, 43L))).thenReturn(List.of(41L, 43L));

        EquipmentRetirementResponse response = service.retire(7L, 5L);

        assertThat(response.id()).isEqualTo(7L);
        assertThat(response.rejectedLoanIds()).containsExactly(41L, 43L);
        assertThat(item.isDeleted()).isTrue();
        verify(equipment).saveAndFlush(item);
    }

    @Test
    void retireWithoutRequestsReturnsEmptyList() {
        Equipment item = stored(7L, "LAB-007", 3, 0L);
        when(usage.lockLoansForRetirement(7L)).thenReturn(List.of());
        when(equipment.findActiveByIdForUpdate(7L)).thenReturn(Optional.of(item));
        when(usage.rejectPendingRequests(7L, 5L, List.of())).thenReturn(List.of());

        assertThat(service.retire(7L, 5L).rejectedLoanIds()).isEmpty();
        assertThat(item.isDeleted()).isTrue();
    }

    @Test
    void retireFailsWhenEquipmentDoesNotExistOrIsAlreadyRetired() {
        when(usage.lockLoansForRetirement(9L)).thenReturn(List.of());
        when(equipment.findActiveByIdForUpdate(9L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.retire(9L, 5L)).isInstanceOf(EquipmentNotFoundException.class);
        verify(usage, never()).rejectPendingRequests(any(), any(), any());
    }

    @Test
    void retireFailsWithActiveLoansAndChangesNothing() {
        Equipment item = stored(7L, "LAB-007", 3, 0L);
        when(usage.lockLoansForRetirement(7L)).thenReturn(List.of(41L));
        when(equipment.findActiveByIdForUpdate(7L)).thenReturn(Optional.of(item));
        when(usage.hasActiveLoans(7L)).thenReturn(true);

        assertThatThrownBy(() -> service.retire(7L, 5L)).isInstanceOf(EquipmentHasActiveLoansException.class)
                .hasMessage("El equipo tiene préstamos activos");
        assertThat(item.isDeleted()).isFalse();
        verify(usage, never()).rejectPendingRequests(any(), any(), any());
        verify(equipment, never()).saveAndFlush(any());
    }

    @Test
    void retirePropagatesConcurrentModificationAndDoesNotRetire() {
        Equipment item = stored(7L, "LAB-007", 3, 0L);
        when(usage.lockLoansForRetirement(7L)).thenReturn(List.of());
        when(equipment.findActiveByIdForUpdate(7L)).thenReturn(Optional.of(item));
        when(usage.rejectPendingRequests(7L, 5L, List.of())).thenThrow(new ConcurrentModificationException());

        assertThatThrownBy(() -> service.retire(7L, 5L)).isInstanceOf(ConcurrentModificationException.class);
        assertThat(item.isDeleted()).isFalse();
    }
}
