package co.prestalab.catalog.api;

import java.time.LocalDate;
import java.util.Collection;
import java.util.Map;

/**
 * Lo que {@code catalog} necesita saber de los prestamos para decidir sobre un equipo (ADR 0001, D-4 y 1.4). La
 * define {@code catalog} y la implementa {@code loans} ({@code EquipmentUsageServiceImpl}), asi que en compilacion solo
 * existe {@code loans -> catalog}.
 *
 * <p>Expone las unidades retenidas en un rango (HU-03, RN-03.2) y las comprometidas (RN-02a.5, RN-02a.6), ambas con
 * el mismo rango efectivo de retencion de {@code loans}. {@code hasActiveLoans}, {@code lockLoansForRetirement} y
 * {@code rejectPendingRequests} se anaden con HU-02b.
 */
public interface EquipmentUsageService {

    /**
     * Unidades retenidas de un equipo por prestamos cuyo rango efectivo de retencion se cruza con {@code [from, to]}
     * (ambos incluidos). Sin prestamos es 0; nunca negativo. Para varios equipos usa la variante por lote.
     *
     * @throws IllegalArgumentException {@code to} es anterior a {@code from}
     */
    int retainedUnits(Long equipmentId, LocalDate from, LocalDate to);

    /**
     * Unidades retenidas de varios equipos en una sola consulta (pagina del catalogo, sin N+1). Devuelve una entrada por
     * cada id recibido, con 0 si no tiene retenciones.
     *
     * @throws IllegalArgumentException {@code to} es anterior a {@code from}
     */
    Map<Long, Integer> retainedUnits(Collection<Long> equipmentIds, LocalDate from, LocalDate to);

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
