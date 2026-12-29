package co.prestalab.shared.entity;

import static org.assertj.core.api.Assertions.assertThat;

import co.prestalab.shared.config.JpaAuditingConfig;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import org.junit.jupiter.api.Test;

class BaseEntityTest {

    private static final ZoneId BOGOTA = ZoneId.of("America/Bogota");

    static class Probe extends BaseEntity {}

    @Test
    void newEntityIsNotDeleted() {
        assertThat(new Probe().isDeleted()).isFalse();
        assertThat(new Probe().getDeletedAt()).isNull();
    }

    @Test
    void softDeleteStampsTheClockTimeAndKeepsTheFirstDate() {
        Probe probe = new Probe();
        Clock first = Clock.fixed(Instant.parse("2026-11-10T14:00:00Z"), BOGOTA);
        Clock later = Clock.fixed(Instant.parse("2026-11-11T14:00:00Z"), BOGOTA);

        probe.softDelete(first);
        probe.softDelete(later);

        assertThat(probe.isDeleted()).isTrue();
        assertThat(probe.getDeletedAt()).isEqualTo(LocalDateTime.of(2026, 11, 10, 9, 0));
    }

    @Test
    void auditingProviderUsesTheInjectedClockInTheInstitutionZone() {
        Clock clock = Clock.fixed(Instant.parse("2026-11-10T14:05:00Z"), BOGOTA);

        var now = new JpaAuditingConfig().auditingDateTimeProvider(clock).getNow();

        assertThat(now).contains(LocalDateTime.of(2026, 11, 10, 9, 5));
    }
}
