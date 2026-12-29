package co.prestalab.catalog.service;

import co.prestalab.catalog.domain.EquipmentStatus;
import co.prestalab.catalog.dto.EquipmentAvailabilityRequest;
import co.prestalab.catalog.dto.EquipmentAvailabilityResponse;
import co.prestalab.catalog.dto.EquipmentRequest;
import co.prestalab.catalog.dto.EquipmentResponse;
import co.prestalab.catalog.dto.EquipmentRetirementResponse;
import co.prestalab.catalog.dto.EquipmentSearchRequest;
import co.prestalab.catalog.entity.Category;
import co.prestalab.catalog.entity.Equipment;
import co.prestalab.catalog.exception.CommittedUnitsException;
import co.prestalab.catalog.exception.EquipmentHasActiveLoansException;
import co.prestalab.catalog.exception.EquipmentNotFoundException;
import co.prestalab.catalog.exception.InventoryCodeExistsException;
import co.prestalab.catalog.api.EquipmentUsageService;
import co.prestalab.catalog.mapper.EquipmentMapper;
import co.prestalab.catalog.repository.CategoryRepository;
import co.prestalab.catalog.repository.EquipmentRepository;
import co.prestalab.shared.dto.PageResponse;
import co.prestalab.shared.exception.ConcurrentModificationException;
import co.prestalab.shared.exception.ValidationException;
import co.prestalab.shared.web.SortWhitelist;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Gestion del catalogo de equipos (HU-02a): alta, edicion, detalle e inventario paginado. Las respuestas se arman
 * dentro de la transaccion (el modulo trabaja con {@code open-in-view=false}). La busqueda con disponibilidad
 * (HU-03) es la unica lectura abierta a los tres roles; la baja (HU-02b) es de ENCARGADO y ADMIN.
 */
@Service
@RequiredArgsConstructor
public class EquipmentService {

    static final String INVENTORY_CODE_CONSTRAINT = "uk_equipment_inventory_code";
    /** Orden permitido del inventario (ADR 0001, 4.2). */
    static final Set<String> SORTABLE = Set.of("name", "inventoryCode");
    /** Orden permitido del catalogo con disponibilidad (ADR 0001, 4.2). */
    static final Set<String> CATALOG_SORTABLE = Set.of("name");
    static final String CATEGORY_NOT_FOUND_MESSAGE = "La categoría no existe";
    static final String VERSION_REQUIRED_MESSAGE = "Este campo es obligatorio";

    private static final Logger log = LoggerFactory.getLogger(EquipmentService.class);

    private final EquipmentRepository equipment;
    private final CategoryRepository categories;
    private final EquipmentUsageService usage;
    private final EquipmentMapper mapper;
    private final Clock clock;

    /**
     * Crea un equipo (RN-02a.1 a RN-02a.3). El codigo duplicado se detecta antes de insertar y, si dos altas
     * simultaneas lo pasan, la restriccion {@code uk_equipment_inventory_code} decide y el perdedor recibe el mismo 409.
     *
     * @throws InventoryCodeExistsException el codigo ya existe, incluso en un equipo dado de baja
     * @throws ValidationException la categoria no existe o esta dada de baja (campo {@code categoryId})
     */
    @Transactional
    public EquipmentResponse create(EquipmentRequest request) {
        String code = request.inventoryCode().strip();
        Category category = requireCategory(request.categoryId());
        if (equipment.existsByInventoryCode(code)) {
            log.info("equipment_create_rejected reason=INVENTORY_CODE_EXISTS");
            throw new InventoryCodeExistsException();
        }
        Equipment created = Equipment.create(code, request.name(), request.description(), category,
                request.totalUnits(), request.status());
        created = saveTranslatingDuplicateCode(created);
        log.info("equipment_created equipmentId={} totalUnits={} status={}", created.getId(), created.getTotalUnits(),
                created.getStatus());
        return mapper.toResponse(created, 0);
    }

    /**
     * Edita un equipo con la fila bloqueada. La {@code version} de la peticion se compara a mano con la del equipo
     * bloqueado (el {@code @Version} de Hibernate no basta: la entidad se carga ya con la version actual). Las
     * unidades totales no pueden reducirse por debajo de las comprometidas (RN-02a.6).
     *
     * @throws EquipmentNotFoundException no existe o esta dado de baja
     * @throws ConcurrentModificationException la version enviada no es la vigente
     * @throws CommittedUnitsException se reduce el total por debajo de lo comprometido
     * @throws InventoryCodeExistsException otro equipo, activo o dado de baja, usa el codigo
     * @throws ValidationException falta la version o la categoria no existe
     */
    @Transactional
    public EquipmentResponse update(Long id, EquipmentRequest request) {
        if (request.version() == null) {
            throw new ValidationException("version", VERSION_REQUIRED_MESSAGE);
        }
        Equipment current = equipment.findActiveByIdForUpdate(id).orElseThrow(EquipmentNotFoundException::new);
        if (current.getVersion() != request.version()) {
            log.info("equipment_update_rejected equipmentId={} reason=CONCURRENT_MODIFICATION", id);
            throw new ConcurrentModificationException();
        }
        String code = request.inventoryCode().strip();
        Category category = requireCategory(request.categoryId());
        if (equipment.existsByInventoryCodeAndIdNot(code, id)) {
            log.info("equipment_update_rejected equipmentId={} reason=INVENTORY_CODE_EXISTS", id);
            throw new InventoryCodeExistsException();
        }
        int committed = usage.committedUnits(id);
        if (request.totalUnits() < current.getTotalUnits() && request.totalUnits() < committed) {
            log.info("equipment_update_rejected equipmentId={} reason=COMMITTED_UNITS committed={}", id, committed);
            throw new CommittedUnitsException(committed);
        }
        current.update(code, request.name(), request.description(), category, request.totalUnits(),
                request.status());
        current = saveTranslatingDuplicateCode(current);
        log.info("equipment_updated equipmentId={} version={}", id, current.getVersion());
        return mapper.toResponse(current, committed);
    }

    /**
     * Da de baja un equipo (HU-02b), en una transaccion y respetando el orden de bloqueo loans, equipment: primero las
     * solicitudes SOLICITADO del equipo, luego el equipo. Con prestamos activos (APROBADO vigente, ENTREGADO o VENCIDO)
     * se rechaza; si no, las solicitudes SOLICITADO se rechazan completas con su historial y evento y el equipo recibe
     * {@code deleted_at}. El historial de prestamos se conserva.
     *
     * @param actorId encargado o ADMIN que da la baja; actor de los rechazos
     * @throws EquipmentNotFoundException no existe o ya esta dado de baja
     * @throws EquipmentHasActiveLoansException tiene prestamos activos
     * @throws ConcurrentModificationException aparecio una solicitud entre los dos bloqueos
     */
    @Transactional
    public EquipmentRetirementResponse retire(Long id, Long actorId) {
        List<Long> lockedRequests = usage.lockLoansForRetirement(id);
        Equipment current = equipment.findActiveByIdForUpdate(id).orElseThrow(EquipmentNotFoundException::new);
        if (usage.hasActiveLoans(id)) {
            log.info("equipment_retire_rejected equipmentId={} reason=EQUIPMENT_HAS_ACTIVE_LOANS", id);
            throw new EquipmentHasActiveLoansException();
        }
        List<Long> rejected = usage.rejectPendingRequests(id, actorId, lockedRequests);
        current.softDelete(clock);
        equipment.saveAndFlush(current);
        log.info("equipment_retired equipmentId={} actorId={} rejectedRequests={}", id, actorId, rejected.size());
        return new EquipmentRetirementResponse(id, List.copyOf(rejected));
    }

    /** Detalle de un equipo activo con sus unidades comprometidas. */
    @Transactional(readOnly = true)
    public EquipmentResponse findById(Long id) {
        Equipment found = equipment.findWithCategoryByIdAndDeletedAtIsNull(id)
                .orElseThrow(EquipmentNotFoundException::new);
        return mapper.toResponse(found, usage.committedUnits(id));
    }

    /**
     * Inventario paginado de equipos activos, ordenado por nombre y luego por id (o por el campo pedido, con el id como
     * desempate). Las unidades comprometidas de toda la pagina se piden en una sola llamada.
     *
     * @throws ValidationException el orden pedido no esta permitido
     */
    @Transactional(readOnly = true)
    public PageResponse<EquipmentResponse> findInventory(EquipmentSearchRequest filter, Pageable pageable) {
        SortWhitelist.require(pageable, SORTABLE);
        Sort sort = pageable.getSort().isSorted() ? pageable.getSort() : Sort.by("name");
        Pageable ordered = PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(), sort.and(Sort.by("id")));
        Page<Equipment> page = equipment.searchActive(EquipmentRepository.containsPattern(filter.q()),
                filter.categoryId(), filter.status(), ordered);
        List<Long> ids = page.getContent().stream().map(Equipment::getId).toList();
        Map<Long, Integer> committed = ids.isEmpty() ? Map.of() : usage.committedUnits(ids);
        return PageResponse.from(page, item -> mapper.toResponse(item, committed.getOrDefault(item.getId(), 0)));
    }

    /**
     * Catalogo con disponibilidad (HU-03): equipos activos filtrados por nombre (parcial) y categoria (exacta), por
     * nombre y luego por id. Las unidades disponibles de la pagina salen de una sola llamada a
     * {@code EquipmentUsageService.retainedUnits}: total menos retenidas en el rango, con minimo 0 (RN-03.2). Un equipo en
     * MANTENIMIENTO se devuelve (la interfaz lo muestra como "No disponible", RN-03.4) con 0 disponibles y sin consultar
     * sus prestamos. El rango ya lo valido el controlador (RN-03.5).
     *
     * @throws ValidationException el orden pedido no esta permitido
     */
    @Transactional(readOnly = true)
    public PageResponse<EquipmentAvailabilityResponse> searchAvailability(EquipmentAvailabilityRequest filter,
            Pageable pageable) {
        SortWhitelist.require(pageable, CATALOG_SORTABLE);
        Sort sort = pageable.getSort().isSorted() ? pageable.getSort() : Sort.by("name");
        Pageable ordered = PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(), sort.and(Sort.by("id")));
        Page<Equipment> page = equipment.searchActive(EquipmentRepository.containsPattern(filter.q()),
                filter.categoryId(), null, ordered);
        List<Long> requestable = page.getContent().stream()
                .filter(item -> item.getStatus() == EquipmentStatus.DISPONIBLE).map(Equipment::getId).toList();
        Map<Long, Integer> retained = requestable.isEmpty() ? Map.of()
                : usage.retainedUnits(requestable, filter.from(), filter.to());
        return PageResponse.from(page, item -> mapper.toAvailability(item, availableUnits(item, retained)));
    }

    private static int availableUnits(Equipment item, Map<Long, Integer> retained) {
        if (item.getStatus() != EquipmentStatus.DISPONIBLE) {
            return 0;
        }
        return Math.max(item.getTotalUnits() - retained.getOrDefault(item.getId(), 0), 0);
    }

    private Category requireCategory(Long categoryId) {
        return categories.findByIdAndDeletedAtIsNull(categoryId)
                .orElseThrow(() -> new ValidationException("categoryId", CATEGORY_NOT_FOUND_MESSAGE));
    }

    private Equipment saveTranslatingDuplicateCode(Equipment toSave) {
        try {
            return equipment.saveAndFlush(toSave);
        } catch (DataIntegrityViolationException ex) {
            if (violatesInventoryCodeUniqueness(ex)) {
                log.info("equipment_save_rejected reason=INVENTORY_CODE_EXISTS race=true");
                throw new InventoryCodeExistsException();
            }
            throw ex;
        }
    }

    private static boolean violatesInventoryCodeUniqueness(Throwable ex) {
        for (Throwable cause = ex; cause != null; cause = cause.getCause()) {
            if (cause instanceof org.hibernate.exception.ConstraintViolationException violation
                    && violation.getConstraintName() != null
                    && violation.getConstraintName().contains(INVENTORY_CODE_CONSTRAINT)) {
                return true;
            }
            if (cause.getMessage() != null && cause.getMessage().contains(INVENTORY_CODE_CONSTRAINT)) {
                return true;
            }
            if (cause.getCause() == cause) {
                break;
            }
        }
        return false;
    }
}
