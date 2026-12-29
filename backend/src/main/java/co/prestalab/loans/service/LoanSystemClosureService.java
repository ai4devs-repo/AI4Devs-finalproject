package co.prestalab.loans.service;

import co.prestalab.loans.domain.LoanStatus;
import co.prestalab.loans.entity.Loan;
import co.prestalab.loans.repository.LoanRepository;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Cierres del sistema, un prestamo por transaccion ({@code REQUIRES_NEW}): bloquea la fila, lee el reloj despues del
 * bloqueo, vuelve a comprobar la condicion y registra la transicion con {@code actorId = null} mediante
 * {@link LoanTransitionService} (historial y {@code LoanStatusChangedEvent}). Es un bean aparte de
 * {@link LoanClosureSweepService} para que la llamada pase por el proxy transaccional. Si el prestamo ya cambio
 * (otra ejecucion, una entrega, una cancelacion) se omite sin error: asi la tarea es idempotente.
 */
@Service
@RequiredArgsConstructor
public class LoanSystemClosureService {

    private static final Logger log = LoggerFactory.getLogger(LoanSystemClosureService.class);

    private final LoanRepository loans;
    private final LoanTransitionService transitions;
    private final Clock clock;

    /**
     * SOLICITADO cuyo dia de inicio ya paso a RECHAZADO "Sin resolver a tiempo" (RN-05a.11).
     *
     * @return {@code true} si lo cerro; {@code false} si ya no aplicaba y se omitio
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean closeUnresolved(Long loanId) {
        Optional<Loan> locked = loans.findActiveByIdForUpdate(loanId);
        LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS);
        if (locked.isEmpty() || locked.get().getStatus() != LoanStatus.SOLICITADO
                || !now.toLocalDate().isAfter(locked.get().getStartDate())) {
            log.info("loan_closure_skipped loanId={} reason=UNRESOLVED_NO_LONGER_APPLIES", loanId);
            return false;
        }
        Loan loan = locked.get();
        loan.closeUnresolved(now);
        transitions.commitTransition(loan, LoanStatus.SOLICITADO, null, now);
        log.info("loan_closed_unresolved loanId={}", loanId);
        return true;
    }

    /**
     * APROBADO con el plazo de recogida vencido a RECHAZADO "No recogido" (RN-05e.1). El limite es inclusivo: a las
     * 10:00:00 cierra, a las 9:59:59 no.
     *
     * @return {@code true} si lo cerro; {@code false} si ya no aplicaba (por ejemplo, se entrego) y se omitio
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean closeNotPickedUp(Long loanId) {
        Optional<Loan> locked = loans.findActiveByIdForUpdate(loanId);
        LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS);
        if (locked.isEmpty() || locked.get().getStatus() != LoanStatus.APROBADO
                || now.isBefore(locked.get().getPickupDeadline())) {
            log.info("loan_closure_skipped loanId={} reason=NOT_PICKED_UP_NO_LONGER_APPLIES", loanId);
            return false;
        }
        Loan loan = locked.get();
        loan.closeNotPickedUp(now);
        transitions.commitTransition(loan, LoanStatus.APROBADO, null, now);
        log.info("loan_closed_not_picked_up loanId={}", loanId);
        return true;
    }
}
