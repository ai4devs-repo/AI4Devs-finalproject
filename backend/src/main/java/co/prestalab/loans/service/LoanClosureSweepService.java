package co.prestalab.loans.service;

import co.prestalab.loans.repository.LoanClosureRepository;
import co.prestalab.shared.exception.InternalJobFailedException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

/**
 * Barrido de los cierres del sistema: lee los ids candidatos en lotes de 200 avanzando por clave y cierra uno a uno con
 * {@link LoanSystemClosureService} (una transaccion por prestamo). Sin transaccion propia. Un prestamo que falla se
 * registra y no impide los demas; al final el barrido lanza {@link InternalJobFailedException}. No marca VENCIDO: eso
 * es SH-02 (PLAB-29).
 */
@Service
@RequiredArgsConstructor
public class LoanClosureSweepService {

    static final int BATCH_SIZE = 200;
    private static final Logger log = LoggerFactory.getLogger(LoanClosureSweepService.class);

    private final LoanClosureRepository candidates;
    private final LoanSystemClosureService closures;

    /**
     * Rechaza las SOLICITADO cuyo dia de inicio es anterior al de {@code now}.
     *
     * @return cuantas cerro
     * @throws InternalJobFailedException alguno fallo (los demas se cerraron igual)
     */
    public int closeUnresolved(LocalDateTime now) {
        return sweep("unresolved",
                afterId -> candidates.findUnresolvedIds(now.toLocalDate(), afterId, PageRequest.ofSize(BATCH_SIZE)),
                closures::closeUnresolved);
    }

    /**
     * Cierra como "No recogido" los APROBADO con el plazo vencido en {@code now} (limite inclusivo).
     *
     * @return cuantos cerro
     * @throws InternalJobFailedException alguno fallo (los demas se cerraron igual)
     */
    public int closeNotPickedUp(LocalDateTime now) {
        return sweep("not-picked-up",
                afterId -> candidates.findNotPickedUpIds(now, afterId, PageRequest.ofSize(BATCH_SIZE)),
                closures::closeNotPickedUp);
    }

    private int sweep(String kind, java.util.function.Function<Long, List<Long>> nextBatch,
            Predicate<Long> close) {
        int closed = 0;
        List<String> failed = new ArrayList<>();
        long afterId = 0L;
        List<Long> batch;
        do {
            batch = nextBatch.apply(afterId);
            for (Long id : batch) {
                afterId = id;
                try {
                    if (close.test(id)) {
                        closed++;
                    }
                } catch (RuntimeException ex) {
                    failed.add("loan:" + id);
                    log.error("loan_closure_failed kind={} loanId={}", kind, id, ex);
                }
            }
        } while (batch.size() == BATCH_SIZE);
        log.info("loan_closure_sweep kind={} closed={} failed={}", kind, closed, failed.size());
        if (!failed.isEmpty()) {
            throw new InternalJobFailedException(failed);
        }
        return closed;
    }
}
