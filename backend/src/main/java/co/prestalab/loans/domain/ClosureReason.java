package co.prestalab.loans.domain;

/**
 * Motivo de cierre de un prestamo RECHAZADO o CANCELADO (columna {@code loans.closure_reason}, migracion V4). Mismos
 * valores y orden que el {@code ENUM} de MySQL. La forma de cada motivo la exige {@code chk_loans_closure_reason} y su
 * ventana de tiempo {@code chk_loans_closure_timing}.
 *
 * <p>Los motivos del sistema tienen texto fijo (se deriva del codigo, no se guarda): "No recogido", "Sin resolver a
 * tiempo" y "Equipo dado de baja". El rechazo manual muestra la nota del encargado y la cancelacion sin nota se
 * muestra "Cancelado por usuario".
 */
public enum ClosureReason {

    /** Rechazo del encargado de una SOLICITADO, con nota de 10 a 250 caracteres (RN-05a.2). */
    RECHAZO_MANUAL(LoanStatus.RECHAZADO, true, false),

    /** Cierre del sistema de un APROBADO cuyo plazo de recogida vencio sin entrega (RN-05e.1). */
    NO_RECOGIDO(LoanStatus.RECHAZADO, false, true),

    /** Cierre del sistema de una SOLICITADO cuyo dia de inicio paso sin resolverse (RN-05a.11). */
    SIN_RESOLVER_A_TIEMPO(LoanStatus.RECHAZADO, false, true),

    /** Rechazo de una SOLICITADO por la baja de uno de sus equipos; actor = quien hizo la baja (RN-02b.3, S-7). */
    EQUIPO_DADO_DE_BAJA(LoanStatus.RECHAZADO, true, false),

    /** Cancelacion del titular antes de la entrega, con nota opcional (SH-07). */
    CANCELACION_USUARIO(LoanStatus.CANCELADO, true, false);

    private final LoanStatus resultingStatus;
    private final boolean requiresActor;
    private final boolean bySystem;

    ClosureReason(LoanStatus resultingStatus, boolean requiresActor, boolean bySystem) {
        this.resultingStatus = resultingStatus;
        this.requiresActor = requiresActor;
        this.bySystem = bySystem;
    }

    /**
     * Texto que ve el estudiante (RN-04.7): la nota del encargado o del titular si la hay; si no, el texto fijo del
     * motivo ("No recogido", "Sin resolver a tiempo", "Equipo dado de baja" o "Cancelado por usuario").
     */
    public String visibleNote(String note) {
        if (note != null && !note.isBlank()) {
            return note;
        }
        return switch (this) {
            case NO_RECOGIDO -> "No recogido";
            case SIN_RESOLVER_A_TIEMPO -> "Sin resolver a tiempo";
            case EQUIPO_DADO_DE_BAJA -> "Equipo dado de baja";
            case CANCELACION_USUARIO -> "Cancelado por usuario";
            case RECHAZO_MANUAL -> null;
        };
    }

    /** Estado en que queda el prestamo con este motivo: RECHAZADO o CANCELADO. */
    public LoanStatus resultingStatus() {
        return resultingStatus;
    }

    /** {@code closed_by} obligatorio (encargado, ADMIN o titular). */
    public boolean requiresActor() {
        return requiresActor;
    }

    /** Lo escribe una tarea programada: {@code closed_by} debe quedar NULL. */
    public boolean bySystem() {
        return bySystem;
    }
}
