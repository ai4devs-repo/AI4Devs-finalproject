package co.prestalab.catalog.service;

import co.prestalab.catalog.api.EquipmentCatalogService;
import co.prestalab.catalog.api.EquipmentSnapshot;
import co.prestalab.catalog.api.EquipmentSummaryView;
import co.prestalab.catalog.entity.Equipment;
import co.prestalab.catalog.repository.EquipmentRepository;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Implementacion de {@link EquipmentCatalogService} (ADR 0001, 1.4): lo que {@code loans} lee y bloquea del catalogo
 * sin tocar sus entidades ni repositorios. Los bloqueos exigen una transaccion abierta y siguen el orden de {@code id}.
 */
@Service
@RequiredArgsConstructor
public class EquipmentCatalogServiceImpl implements EquipmentCatalogService {

    private static final Logger log = LoggerFactory.getLogger(EquipmentCatalogServiceImpl.class);

    private final EquipmentRepository equipment;

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public List<EquipmentSnapshot> lockForShare(Collection<Long> equipmentIds) {
        Set<Long> ids = distinct(equipmentIds);
        return ids.isEmpty() ? List.of()
                : equipment.findActiveByIdInForShare(ids).stream().map(EquipmentCatalogServiceImpl::snapshot).toList();
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public List<EquipmentSnapshot> lockForUpdate(Collection<Long> equipmentIds) {
        Set<Long> ids = distinct(equipmentIds);
        return ids.isEmpty() ? List.of()
                : equipment.findActiveByIdInForUpdate(ids).stream().map(EquipmentCatalogServiceImpl::snapshot).toList();
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Map<Long, Integer> decreaseTotalUnits(Map<Long, Integer> unitsById) {
        Map<Long, Integer> totals = new LinkedHashMap<>();
        if (unitsById == null || unitsById.isEmpty()) {
            return totals;
        }
        for (Equipment item : equipment.findAllByIdInForUpdateIncludingRetired(unitsById.keySet())) {
            int requested = unitsById.get(item.getId());
            int units = Math.min(requested, item.getTotalUnits());
            if (units < requested) {
                log.warn("equipment_decrease_capped equipmentId={} requested={} total={}", item.getId(), requested,
                        item.getTotalUnits());
            }
            if (units > 0) {
                item.decreaseTotalUnits(units);
            }
            totals.put(item.getId(), item.getTotalUnits());
        }
        return totals;
    }

    @Override
    @Transactional(readOnly = true)
    public Map<Long, EquipmentSummaryView> findSummaries(Collection<Long> equipmentIds) {
        Map<Long, EquipmentSummaryView> summaries = new LinkedHashMap<>();
        Set<Long> ids = distinct(equipmentIds);
        if (ids.isEmpty()) {
            return summaries;
        }
        for (Equipment item : equipment.findAllByIdIncludingRetired(ids)) {
            summaries.put(item.getId(), new EquipmentSummaryView(item.getId(), item.getInventoryCode(), item.getName()));
        }
        return summaries;
    }

    @Override
    @Transactional(readOnly = true)
    public Map<String, Long> findIdsByInventoryCodes(Collection<String> inventoryCodes) {
        Map<String, Long> ids = new LinkedHashMap<>();
        if (inventoryCodes == null) {
            return ids;
        }
        Set<String> codes = new LinkedHashSet<>(inventoryCodes);
        codes.remove(null);
        if (codes.isEmpty()) {
            return ids;
        }
        for (Equipment item : equipment.findAllByInventoryCodeIn(codes)) {
            ids.put(item.getInventoryCode(), item.getId());
        }
        return ids;
    }

    private static EquipmentSnapshot snapshot(Equipment item) {
        return new EquipmentSnapshot(item.getId(), item.getInventoryCode(), item.getName(), item.getTotalUnits(),
                item.isRequestable());
    }

    private static Set<Long> distinct(Collection<Long> ids) {
        Set<Long> distinct = new LinkedHashSet<>(ids);
        distinct.remove(null);
        return distinct;
    }
}
