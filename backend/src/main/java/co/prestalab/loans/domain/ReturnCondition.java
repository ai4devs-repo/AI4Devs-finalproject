package co.prestalab.loans.domain;

/**
 * Estado en que vuelven las unidades de un equipo al devolver un prestamo (columna
 * {@code loan_item_returns.item_condition}, migracion V5; PA-6, RN-05c.2).
 *
 * <p>La columna de MySQL admite ya los 4 estados ({@code BUENO}, {@code CON_DESPERFECTOS}, {@code DANADO},
 * {@code PERDIDO}), pero este enum tiene solo los dos de HU-05c hasta PLAB-22 (ajuste A-10, P-E2-6): Jackson rechaza
 * cualquier otro valor con 400 {@code MALFORMED_REQUEST} y el contrato generado solo documenta lo implementado.
 * PLAB-22 anade {@code DANADO} y {@code PERDIDO} al final, en el mismo orden que el {@code ENUM} de la base.
 */
public enum ReturnCondition {

    /** Unidades en buen estado: vuelven a la disponibilidad de inmediato (RN-05c.4). Observacion opcional. */
    BUENO,

    /** Unidades utiles con desperfectos: vuelven a la disponibilidad; observacion obligatoria (RN-05c.3). */
    CON_DESPERFECTOS;

    /** Observacion obligatoria en la linea (RN-05c.3, RN-05d.1; {@code chk_loan_item_returns_notes}). */
    public boolean requiresNotes() {
        return this != BUENO;
    }
}
