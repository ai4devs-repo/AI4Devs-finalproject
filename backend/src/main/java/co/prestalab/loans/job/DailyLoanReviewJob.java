package co.prestalab.loans.job;

import co.prestalab.loans.service.LoanClosureSweepService;
import co.prestalab.shared.job.InternalJob;
import co.prestalab.shared.job.JobExecutor;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Revision de las 00:05 (America/Bogota), grupo {@code daily}: rechaza las SOLICITADO cuyo dia de inicio paso
 * ("Sin resolver a tiempo", RN-05a.11). Por ahora no marca VENCIDO (SH-02, PLAB-29). En Vercel la dispara el cron con
 * {@code GET /api/internal/jobs/daily}; el {@code @Scheduled} cubre al contenedor siempre encendido. Es idempotente.
 */
@Component
@RequiredArgsConstructor
public class DailyLoanReviewJob implements InternalJob {

    public static final String NAME = "daily-review";
    public static final String GROUP = "daily";

    private final LoanClosureSweepService sweep;
    private final JobExecutor executor;
    private final Clock clock;

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public Optional<String> group() {
        return Optional.of(GROUP);
    }

    @Override
    public void run(Instant now) {
        sweep.closeUnresolved(LocalDateTime.ofInstant(now, clock.getZone()));
    }

    @Scheduled(cron = "0 5 0 * * *", zone = "${prestalab.time-zone}")
    void scheduled() {
        executor.execute(this);
    }
}
