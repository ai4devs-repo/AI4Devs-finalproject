package co.prestalab.loans.api;

import java.time.LocalDate;
import java.util.List;

/**
 * Datos de un prestamo que {@code notifications} muestra en una alerta (ADR 0001, 1.4): titular, equipos y cantidades,
 * fechas y motivo visible del cierre. {@code endDate} es la fecha fin efectiva si ya existe y, si no, la solicitada.
 * {@code reason} es el texto visible del cierre ("No recogido", "Sin resolver a tiempo"...) o {@code null}.
 * Dato de presentacion, nunca la entidad.
 */
public record LoanNotificationView(Long loanId, Long studentId, String requester, List<Item> items,
        LocalDate startDate, LocalDate endDate, String reason) {

    /** Equipo y cantidad de la solicitud. */
    public record Item(String name, int quantity) {}
}
