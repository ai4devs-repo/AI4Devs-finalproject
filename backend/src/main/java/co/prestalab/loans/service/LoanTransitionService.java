package co.prestalab.loans.service;

import co.prestalab.loans.api.event.LoanStatusChangedEvent;
import co.prestalab.loans.domain.LoanStateMachine;
import co.prestalab.loans.domain.LoanStatus;
import co.prestalab.loans.entity.Loan;
import co.prestalab.loans.entity.LoanStatusHistory;
import co.prestalab.loans.exception.LoanNotFoundException;
import co.prestalab.loans.repository.LoanRepository;
import co.prestalab.loans.repository.LoanStatusHistoryRepository;
import co.prestalab.shared.exception.ConcurrentModificationException;
import jakarta.persistence.EntityManager;
import java.time.LocalDateTime;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Unico punto que registra los cambios de estado de un prestamo (ADR 0001, D-6): valida la transicion con
 * {@link LoanStateMachine}, inserta la fila de {@code loan_status_history} con el instante del {@code Clock} y publica
 * {@link LoanStatusChangedEvent}, todo en la transaccion del caso de uso (propagacion {@code MANDATORY}). No hay
 * {@code AuditService} generico.
 *
 * <p>La creacion de solicitudes usa {@link #recordCreation}. Los demas casos de uso (PLAB-67 en adelante) leen el
 * prestamo bloqueado ({@code FOR UPDATE}), aplican el metodo de transicion de la entidad {@link Loan} (que valida las
 * reglas de una sola fila) y llaman a {@link #commitTransition}: escribe con un {@code UPDATE} condicionado al
 * estado esperado y a la version leida y, si no afecta ninguna fila, responde 409 {@code CONCURRENT_MODIFICATION};
 * luego inserta el historial y publica el evento. El evento no tiene oyente todavia (PLAB-64).
 */
@Service
@RequiredArgsConstructor
public class LoanTransitionService {

    private static final Logger log = LoggerFactory.getLogger(LoanTransitionService.class);

    private final LoanStatusHistoryRepository history;
    private final ApplicationEventPublisher events;
    private final LoanRepository loans;
    private final EntityManager entityManager;

    /**
     * Fila {@code NULL -> SOLICITADO} de una solicitud recien guardada; {@code actorId} es el estudiante que la crea.
     *
     * @return la fila de historial insertada
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public LoanStatusHistory recordCreation(Loan loan, Long actorId, LocalDateTime at) {
        return record(loan, null, actorId, at);
    }

    /**
     * Registra que {@code loan} paso de {@code from} a su estado actual (el que dejo el metodo de transicion de la
     * entidad). {@code actorId} es {@code null} cuando actua el sistema.
     *
     * @throws co.prestalab.loans.exception.InvalidLoanTransitionException la transicion no existe
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public LoanStatusHistory recordTransition(Loan loan, LoanStatus from, Long actorId, LocalDateTime at) {
        if (from == null) {
            throw new IllegalArgumentException("from es obligatorio; para la creacion usa recordCreation");
        }
        return record(loan, from, actorId, at);
    }

    /**
     * Persiste la transicion que {@code changed} ya aplico en memoria (por ejemplo {@code approve}) con
     * un {@code UPDATE} condicionado a {@code status = from} y a la version leida, inserta la fila de historial y publica el evento.
     * Valida antes la transicion y su motivo con {@link LoanStateMachine}. {@code changed} queda desasociado de la
     * sesion (para que Hibernate no emita su propio UPDATE por version antes del condicional) y se devuelve la fila
     * recien leida, con la version y {@code effective_end_date} reales.
     *
     * @param actorId quien actua; {@code null} cuando actua el sistema
     * @return el prestamo ya en su nuevo estado
     * @throws co.prestalab.loans.exception.InvalidLoanTransitionException la transicion no existe
     * @throws ConcurrentModificationException el prestamo ya no esta en {@code from} o cambio de version
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public Loan commitTransition(Loan changed, LoanStatus from, Long actorId, LocalDateTime at) {
        if (from == null) {
            throw new IllegalArgumentException("from es obligatorio; para la creacion usa recordCreation");
        }
        LoanStateMachine.requireValid(from, changed.getStatus(), changed.getClosureReason());
        Long id = changed.getId();
        LoanRepository.TransitionValues values = LoanRepository.TransitionValues.of(changed, from, at);
        entityManager.detach(changed);
        if (loans.applyTransition(values) != 1) {
            log.warn("loan_transition_conflict loanId={} expected={}", id, from);
            throw new ConcurrentModificationException();
        }
        Loan stored = loans.findByIdAndDeletedAtIsNull(id).orElseThrow(LoanNotFoundException::new);
        record(stored, from, actorId, at);
        return stored;
    }

    private LoanStatusHistory record(Loan loan, LoanStatus from, Long actorId, LocalDateTime at) {
        LoanStatus to = loan.getStatus();
        LoanStateMachine.requireValid(from, to, loan.getClosureReason());
        LoanStatusHistory entry = history.save(LoanStatusHistory.record(loan, from, to, actorId, at));
        log.info("loan_transition loanId={} from={} to={} actor={}", loan.getId(), from, to,
                actorId == null ? "SYSTEM" : actorId);
        events.publishEvent(new LoanStatusChangedEvent(loan.getId(), loan.getStudentId(),
                from == null ? null : from.name(), to.name(),
                loan.getClosureReason() == null ? null : loan.getClosureReason().name(), actorId, entry.getChangedAt(),
                loan.getEffectiveEndDate()));
        return entry;
    }
}
