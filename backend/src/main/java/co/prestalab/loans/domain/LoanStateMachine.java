package co.prestalab.loans.domain;

import co.prestalab.loans.exception.InvalidLoanTransitionException;
import co.prestalab.shared.exception.ErrorCode;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/**
 * Diagrama de estados del prestamo (readme 3.1, ADR D-6): unica definicion de las transiciones validas. Dominio puro,
 * sin Spring ni JPA. {@code LoanTransitionService} la consulta antes de registrar cualquier cambio de estado, de modo
 * que ningun caso de uso (aprobar, rechazar, entregar, devolver, cancelar o las tareas programadas) pueda saltarse el
 * ciclo de vida.
 *
 * <pre>
 *   (creacion) -> SOLICITADO -> APROBADO -> ENTREGADO -> DEVUELTO
 *                    |             |            |           ^
 *                    |             |            +-> VENCIDO +
 *                    +-> RECHAZADO <+ (APROBADO: solo "No recogido", automatico)
 *                    +-> CANCELADO <+ (SOLICITADO o APROBADO, antes de la entrega)
 * </pre>
 *
 * <p>RECHAZADO, CANCELADO y DEVUELTO son finales. Un RECHAZADO o CANCELADO lleva siempre su {@link ClosureReason}; un
 * APROBADO solo se "rechaza" con {@link ClosureReason#NO_RECOGIDO} (nunca a mano, RN-05a.1) y el resto de estados no
 * lleva motivo. Los plazos, el horario y la titularidad no son del diagrama: los comprueba cada caso de uso.
 */
public final class LoanStateMachine {

    private static final Map<LoanStatus, Set<LoanStatus>> TRANSITIONS = new EnumMap<>(LoanStatus.class);
    private static final Set<LoanStatus> IN_PROGRESS = EnumSet.of(LoanStatus.SOLICITADO, LoanStatus.APROBADO,
            LoanStatus.ENTREGADO, LoanStatus.VENCIDO);

    static {
        TRANSITIONS.put(LoanStatus.SOLICITADO,
                EnumSet.of(LoanStatus.APROBADO, LoanStatus.RECHAZADO, LoanStatus.CANCELADO));
        TRANSITIONS.put(LoanStatus.APROBADO,
                EnumSet.of(LoanStatus.ENTREGADO, LoanStatus.RECHAZADO, LoanStatus.CANCELADO));
        TRANSITIONS.put(LoanStatus.ENTREGADO, EnumSet.of(LoanStatus.VENCIDO, LoanStatus.DEVUELTO));
        TRANSITIONS.put(LoanStatus.VENCIDO, EnumSet.of(LoanStatus.DEVUELTO));
        TRANSITIONS.put(LoanStatus.RECHAZADO, EnumSet.noneOf(LoanStatus.class));
        TRANSITIONS.put(LoanStatus.CANCELADO, EnumSet.noneOf(LoanStatus.class));
        TRANSITIONS.put(LoanStatus.DEVUELTO, EnumSet.noneOf(LoanStatus.class));
    }

    private LoanStateMachine() {}

    /** Estados a los que puede pasar {@code from}; vacio en los finales. */
    public static Set<LoanStatus> successors(LoanStatus from) {
        return EnumSet.copyOf(TRANSITIONS.get(requireNonNull(from)));
    }

    /** RECHAZADO, CANCELADO y DEVUELTO: no admiten ninguna transicion. */
    public static boolean isFinal(LoanStatus status) {
        return TRANSITIONS.get(requireNonNull(status)).isEmpty();
    }

    /** SOLICITADO, APROBADO, ENTREGADO o VENCIDO: cuenta para el limite de 3 y bloquea la baja de la cuenta. */
    public static boolean isInProgress(LoanStatus status) {
        return IN_PROGRESS.contains(requireNonNull(status));
    }

    /**
     * Si el diagrama permite pasar de {@code from} a {@code to}. {@code from == null} es la creacion: solo se nace en
     * SOLICITADO (RN-04.5). No evalua el motivo de cierre: ver {@link #isValid(LoanStatus, LoanStatus, ClosureReason)}.
     */
    public static boolean isValid(LoanStatus from, LoanStatus to) {
        if (to == null) {
            return false;
        }
        if (from == null) {
            return to == LoanStatus.SOLICITADO;
        }
        return TRANSITIONS.get(from).contains(to);
    }

    /**
     * Como {@link #isValid(LoanStatus, LoanStatus)} y ademas exige la coherencia del motivo de cierre: RECHAZADO
     * desde SOLICITADO lleva un rechazo (manual, sin resolver o baja del equipo) y desde APROBADO solo NO_RECOGIDO;
     * CANCELADO lleva CANCELACION_USUARIO; los demas destinos no llevan motivo.
     */
    public static boolean isValid(LoanStatus from, LoanStatus to, ClosureReason reason) {
        if (!isValid(from, to)) {
            return false;
        }
        return switch (to) {
            case RECHAZADO -> reason != null && reason.resultingStatus() == LoanStatus.RECHAZADO
                    && (reason == ClosureReason.NO_RECOGIDO) == (from == LoanStatus.APROBADO);
            case CANCELADO -> reason == ClosureReason.CANCELACION_USUARIO;
            default -> reason == null;
        };
    }

    /**
     * Rechaza con 409 toda transicion que no exista. El codigo da el mensaje de la historia segun el destino.
     *
     * @throws InvalidLoanTransitionException la transicion no es valida
     * @throws IllegalArgumentException la transicion existe pero el motivo es incoherente (error de programacion)
     */
    public static void requireValid(LoanStatus from, LoanStatus to, ClosureReason reason) {
        if (!isValid(from, to)) {
            throw new InvalidLoanTransitionException(rejectionCode(from, to));
        }
        if (!isValid(from, to, reason)) {
            throw new IllegalArgumentException("Motivo de cierre incoherente: " + from + " -> " + to + " con " + reason);
        }
    }

    /** Mensaje de la historia para una transicion inexistente, segun el estado al que se queria llegar. */
    static ErrorCode rejectionCode(LoanStatus from, LoanStatus to) {
        if (to == null) {
            throw new IllegalArgumentException("to es obligatorio");
        }
        return switch (to) {
            case APROBADO, RECHAZADO, SOLICITADO -> ErrorCode.LOAN_NOT_PENDING;
            case ENTREGADO -> ErrorCode.LOAN_NOT_APPROVED;
            case VENCIDO, DEVUELTO -> ErrorCode.LOAN_NOT_DELIVERED;
            case CANCELADO -> from == LoanStatus.ENTREGADO ? ErrorCode.LOAN_ALREADY_DELIVERED
                    : ErrorCode.LOAN_NOT_CANCELLABLE;
        };
    }

    private static LoanStatus requireNonNull(LoanStatus status) {
        if (status == null) {
            throw new IllegalArgumentException("status es obligatorio");
        }
        return status;
    }
}
