package co.prestalab.catalog.api;

import java.util.Collection;
import java.util.List;
import java.util.Map;

/**
 * Lo que {@code loans} necesita del catalogo (ADR 0001, 1.4). La implementa {@code catalog}. Los metodos que bloquean
 * exigen una transaccion abierta ({@code MANDATORY}) y bloquean en orden de {@code id} ascendente (orden de bloqueo
 * users, loans, equipment), asi dos transacciones que piden los mismos equipos nunca se interbloquean.
 */
public interface EquipmentCatalogService {

    /**
     * Bloquea con {@code FOR SHARE} los equipos activos indicados y devuelve su estado, por {@code id} ascendente. No
     * se cruza con una baja o edicion simultanea (RN-02b.4) pero no serializa a quienes solo solicitan. Los ids
     * inexistentes o dados de baja no aparecen: el llamador decide que significa su ausencia.
     */
    List<EquipmentSnapshot> lockForShare(Collection<Long> equipmentIds);

    /**
     * Igual que {@link #lockForShare} con {@code FOR UPDATE}: serializa las operaciones que pueden reducir el margen
     * (aprobacion, entrega, devolucion con perdida).
     */
    List<EquipmentSnapshot> lockForUpdate(Collection<Long> equipmentIds);

    /**
     * Resta unidades del total de cada equipo por devolucion con unidades DANADO o PERDIDO (RN-05d.2). Bloquea con
     * {@code FOR UPDATE} en orden de {@code id} ascendente e incluye equipos en MANTENIMIENTO y dados de baja: una
     * devolucion nunca falla por el estado del equipo. Si se piden mas unidades de las que quedan, el total queda en 0
     * (WARN). No aplica la regla de unidades comprometidas (RN-02a.6).
     *
     * @param unitsById unidades a restar por equipo (cada una al menos 1)
     * @return total resultante de cada equipo, por {@code id} ascendente
     */
    Map<Long, Integer> decreaseTotalUnits(Map<Long, Integer> unitsById);

    /** Codigo y nombre de los equipos, incluidos los dados de baja, en una sola consulta. */
    Map<Long, EquipmentSummaryView> findSummaries(Collection<Long> equipmentIds);

    /**
     * Ids de los equipos con alguno de los codigos de inventario indicados, incluidos los dados de baja, en una sola
     * consulta e indexados por codigo. Los codigos que no existen no aparecen. Es una lectura sin efectos; la usa el
     * sembrador de demostracion de {@code loans} para localizar equipos sin leer la tabla {@code equipment}.
     */
    Map<String, Long> findIdsByInventoryCodes(Collection<String> inventoryCodes);
}
