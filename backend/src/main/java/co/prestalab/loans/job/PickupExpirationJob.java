package co.prestalab.loans.job;

import co.prestalab.loans.service.LoanClosureSweepService;
import co.prestalab.shared.job.InternalJob;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Cierre de no recogidos (HU-05e): cada minuto pasa a RECHAZADO "No recogido" todo APROBADO con el plazo de recogida
 * vencido (limite inclusivo). Sin grupo: solo se dispara por su nombre ({@code /api/internal/jobs/pickup-expiration}),
 * porque necesita una ejecucion por minuto y el cron de Vercel es diario. Tras un contenedor suspendido se pone al dia
 * al despertar; mientras tanto las lecturas ya aplican el plazo (A-12). Es idempotente.
 */
@Component
@RequiredArgsConstructor
public class PickupExpirationJob implements InternalJob {

    public static final String NAME = "pickup-expiration";
    private static final Logger log = LoggerFactory.getLogger(PickupExpirationJob.class);

    private final LoanClosureSweepService sweep;
    private final Clock clock;

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public void run(Instant now) {
        sweep.closeNotPickedUp(LocalDateTime.ofInstant(now, clock.getZone()));
    }

    @Scheduled(fixedDelayString = "PT60S", initialDelayString = "PT10S")
    void scheduled() {
        try {
            run(clock.instant());
        } catch (RuntimeException ex) {
            log.error("job_failed job={} trigger=scheduled", NAME, ex);
        }
    }
}
