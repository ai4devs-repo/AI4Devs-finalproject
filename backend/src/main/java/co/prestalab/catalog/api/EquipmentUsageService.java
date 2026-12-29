package co.prestalab.catalog.api;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Map;

/**
 * Lo que {@code catalog} necesita saber de los prestamos para decidir sobre un equipo (ADR 0001, D-4 y 1.4). La
 * define {@code catalog} y la implementa {@code loans} ({@code EquipmentUsageServiceImpl}), asi que en compilacion solo
 * existe {@code loans -> catalog}.
 *
 * <p>Expone las unidades retenidas en un rango (HU-03, RN-03.2) y las comprometidas (RN-02a.5, RN-02a.6), ambas con
 * el mismo rango efectivo de retencion de {@code loans}. La baja (HU-02b, RN-02b.2 y RN-02b.3) usa
 * {@code lockLoansForRetirement}, {@code hasActiveLoans} y {@code rejectPendingRequests}.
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

    /**
     * Bloquea (en orden de id ascendente) las solicitudes SOLICITADO que incluyen el equipo y devuelve sus ids (HU-02b,
     * paso 1: primero {@code loans}, luego {@code equipment}). Debe llamarse dentro de la transaccion de la baja.
     */
    List<Long> lockLoansForRetirement(Long equipmentId);

    /**
     * Indica si el equipo tiene prestamos activos que impiden la baja (RN-02b.2): APROBADO con plazo de recogida
     * vigente, ENTREGADO o VENCIDO. Un APROBADO con plazo vencido no cuenta (su tarea lo cierra despues).
     */
    boolean hasActiveLoans(Long equipmentId);

    /**
     * Rechaza completas las solicitudes SOLICITADO del equipo (RN-02b.3). Con inicio hoy o futuro, motivo "Equipo dado
     * de baja" y {@code actorId} como actor; con inicio ya pasado, "Sin resolver a tiempo" sin actor. Cada cambio deja
     * historial y evento.
     *
     * @param lockedLoanIds ids devueltos por {@link #lockLoansForRetirement}
     * @return ids rechazados por la baja (sin los cerrados como "Sin resolver a tiempo")
     * @throws co.prestalab.shared.exception.ConcurrentModificationException aparecio una solicitud no bloqueada
     */
    List<Long> rejectPendingRequests(Long equipmentId, Long actorId, Collection<Long> lockedLoanIds);
}
