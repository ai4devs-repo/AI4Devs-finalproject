package co.prestalab.loans.domain;

/**
 * Estado de un prestamo (columnas {@code loans.status}, {@code loan_status_history.from_status} y {@code to_status};
 * migracion V4). Mismos valores y en el mismo orden que el {@code ENUM} de MySQL.
 *
 * <p>Transiciones validas (diagrama de estados del readme 3.1, exigidas tambien por
 * {@code chk_loan_status_history_transition}): SOLICITADO a APROBADO, RECHAZADO o CANCELADO; APROBADO a ENTREGADO,
 * RECHAZADO ("No recogido", solo el sistema) o CANCELADO; ENTREGADO a VENCIDO o DEVUELTO; VENCIDO a DEVUELTO.
 * RECHAZADO, CANCELADO y DEVUELTO son finales. La validacion de transiciones del caso de uso es de
 * {@code LoanStateMachine} (PLAB-60).
 */
public enum LoanStatus {
    SOLICITADO,
    APROBADO,
    RECHAZADO,
    CANCELADO,
    ENTREGADO,
    VENCIDO,
    DEVUELTO
}
