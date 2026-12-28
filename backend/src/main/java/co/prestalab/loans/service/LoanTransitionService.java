package co.prestalab.loans.service;

import co.prestalab.loans.api.event.LoanStatusChangedEvent;
import co.prestalab.loans.domain.LoanStateMachine;
import co.prestalab.loans.domain.LoanStatus;
import co.prestalab.loans.entity.Loan;
import co.prestalab.loans.entity.LoanStatusHistory;
import co.prestalab.loans.repository.LoanStatusHistoryRepository;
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
 * <p>Hoy la usa la creacion de solicitudes. Los casos de uso de PLAB-67 en adelante aplican primero el metodo de
 * transicion de la entidad {@link Loan} con la fila bloqueada ({@code FOR UPDATE}, {@code @Version}) y llaman a
 * {@link #recordTransition}; el {@code UPDATE ... WHERE status = <esperado>} de las tareas programadas se anade con
 * ellas. El evento no tiene oyente todavia (PLAB-64).
 */
@Service
@RequiredArgsConstructor
public class LoanTransitionService {

    private static final Logger log = LoggerFactory.getLogger(LoanTransitionService.class);

    private final LoanStatusHistoryRepository history;
    private final ApplicationEventPublisher events;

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
