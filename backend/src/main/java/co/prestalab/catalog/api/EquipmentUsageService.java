package co.prestalab.catalog.api;

import java.util.Collection;
import java.util.Map;

/**
 * Lo que {@code catalog} necesita saber de los prestamos para decidir sobre un equipo (ADR 0001, D-4 y 1.4). La
 * define {@code catalog} y la implementa {@code loans} ({@code EquipmentUsageServiceImpl}), asi que en compilacion solo
 * existe {@code loans -> catalog}.
 *
 * <p>Hoy solo expone las unidades comprometidas (RN-02a.5, RN-02a.6). {@code retainedUnits}, {@code hasActiveLoans},
 * {@code lockLoansForRetirement} y {@code rejectPendingRequests} se anaden con HU-03 y HU-02b.
 */
public interface EquipmentUsageService {

    /**
     * Unidades comprometidas de un equipo (RN-02a.5): el maximo, entre todos los dias desde hoy en adelante, de las
     * unidades retenidas ese dia por prestamos activos. Nunca negativo. Sin prestamos es 0.
     */
    int committedUnits(Long equipmentId);

    /**
     * Unidades comprometidas de varios equipos en una sola consulta (paginas del inventario, sin N+1). Devuelve una
     * entrada por cada id recibido, con 0 si no tiene prestamos.
     */
    Map<Long, Integer> committedUnits(Collection<Long> equipmentIds);
}
