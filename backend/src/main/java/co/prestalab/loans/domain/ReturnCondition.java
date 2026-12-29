package co.prestalab.loans.domain;

/**
 * Estado en que vuelven las unidades de un equipo al devolver un prestamo (columna
 * {@code loan_item_returns.item_condition}, migracion V5; PA-6, RN-05c.2, RN-05d.1).
 *
 * <p>Los 4 valores van en el mismo orden que el {@code ENUM} de la base. Jackson rechaza cualquier otro texto (por
 * ejemplo "DAÑADO" con tilde o "bueno") con 400 {@code MALFORMED_REQUEST}.
 */
public enum ReturnCondition {

    /** Unidades en buen estado: vuelven a la disponibilidad de inmediato (RN-05c.4). Observacion opcional. */
    BUENO,

    /** Unidades utiles con desperfectos: vuelven a la disponibilidad; observacion obligatoria (RN-05c.3). */
    CON_DESPERFECTOS,

    /** Unidades danadas: se restan del total del equipo; observacion obligatoria (RN-05d.1, RN-05d.2). */
    DANADO,

    /** Unidades perdidas: se restan del total del equipo; observacion obligatoria (RN-05d.1, RN-05d.2). */
    PERDIDO;

    /** Observacion obligatoria en la linea (RN-05c.3, RN-05d.1; {@code chk_loan_item_returns_notes}). */
    public boolean requiresNotes() {
        return this != BUENO;
    }

    /** Las unidades salen del inventario y no vuelven a la disponibilidad (RN-05d.2). */
    public boolean reducesInventory() {
        return this == DANADO || this == PERDIDO;
    }
}
