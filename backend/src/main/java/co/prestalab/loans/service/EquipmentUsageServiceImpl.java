package co.prestalab.loans.service;

import co.prestalab.catalog.api.EquipmentUsageService;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * Implementacion provisional de {@link EquipmentUsageService} (A-5 del plan tecnico de la entrega 2): mientras no existan
 * prestamos (esquema de PLAB-56) no hay unidades comprometidas, asi que devuelve 0. PLAB-57 la sustituye por el calculo
 * real con la misma {@code RetentionRange} que la disponibilidad.
 */
@Service
public class EquipmentUsageServiceImpl implements EquipmentUsageService {

    @Override
    public int committedUnits(Long equipmentId) {
        return 0;
    }

    @Override
    public Map<Long, Integer> committedUnits(Collection<Long> equipmentIds) {
        Map<Long, Integer> committed = new LinkedHashMap<>();
        equipmentIds.forEach(id -> committed.put(id, 0));
        return committed;
    }
}
