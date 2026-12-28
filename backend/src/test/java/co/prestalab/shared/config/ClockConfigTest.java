package co.prestalab.shared.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class ClockConfigTest {

    private static final ZoneId BOGOTA = ZoneId.of("America/Bogota");
    private static final PrestaLabProperties.ClockSettings NONE =
            new PrestaLabProperties.ClockSettings(null, LocalTime.of(9, 0));
    /** 2026-12-27 20:30 en Bogota. */
    private final Clock system = Clock.fixed(Instant.parse("2026-12-28T01:30:00Z"), BOGOTA);

    @Test
    void zoneComesFromProperties() {
        PrestaLabProperties props = properties("America/Bogota");

        assertThat(new ClockConfig().institutionZone(props)).isEqualTo(BOGOTA);
    }

    @Test
    void invalidZoneFailsFast() {
        assertThatThrownBy(() -> new ClockConfig().institutionZone(properties("No/Existe")))
                .isInstanceOf(java.time.DateTimeException.class);
    }

    @Test
    void withoutE2eProfileTheClockIsTheSystemClock() {
        Clock clock = ClockConfig.build(system, NONE, false, false);

        assertThat(clock).isSameAs(system);
    }

    @Test
    void e2eStartsAtNineOfTodayInBogota() {
        Clock clock = ClockConfig.build(system, NONE, true, false);

        ZonedDateTime now = ZonedDateTime.now(clock);
        assertThat(now.toLocalDate()).hasToString("2026-12-27");
        assertThat(now.toLocalTime()).isEqualTo(LocalTime.of(9, 0));
        assertThat(clock.getZone()).isEqualTo(BOGOTA);
    }

    @Test
    void e2eClockKeepsAdvancing() {
        // Reloj base que avanza: el desplazado conserva la diferencia.
        Clock moving = new Clock() {
            private int calls;

            @Override
            public ZoneId getZone() {
                return BOGOTA;
            }

            @Override
            public Clock withZone(ZoneId zone) {
                return this;
            }

            @Override
            public Instant instant() {
                return Instant.parse("2026-12-28T01:30:00Z").plusSeconds(60L * calls++);
            }
        };

        Clock clock = ClockConfig.build(moving, NONE, true, false);

        Instant first = clock.instant();
        Instant second = clock.instant();
        assertThat(Duration.between(first, second)).isEqualTo(Duration.ofMinutes(1));
    }

    @Test
    void e2eHonorsFixedStartOverride() {
        var settings = new PrestaLabProperties.ClockSettings("2026-11-10T09:00:00-05:00", LocalTime.of(9, 0));

        Clock clock = ClockConfig.build(system, settings, true, false);

        assertThat(clock.instant()).isEqualTo(Instant.parse("2026-11-10T14:00:00Z"));
    }

    @Test
    void e2eTogetherWithProdFailsToStart() {
        assertThatThrownBy(() -> ClockConfig.build(system, NONE, true, true))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("prohibido junto al perfil prod");
    }

    @Test
    void fixedStartWithoutE2eFailsToStart() {
        var settings = new PrestaLabProperties.ClockSettings("2026-11-10T09:00:00-05:00", LocalTime.of(9, 0));

        assertThatThrownBy(() -> ClockConfig.build(system, settings, false, false))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("solo se admite con el perfil e2e");
    }

    @Test
    void contextFailsWhenE2eAndProdProfilesAreActive() {
        new ApplicationContextRunner()
                .withUserConfiguration(ClockConfig.class, PropsConfig.class)
                .withInitializer(ctx -> ctx.getEnvironment().setActiveProfiles("prod", "e2e"))
                .run(ctx -> assertThat(ctx).hasFailed());
    }

    @Test
    void contextWithE2eProfileExposesTheShiftedClock() {
        new ApplicationContextRunner()
                .withUserConfiguration(ClockConfig.class, PropsConfig.class)
                .withInitializer(ctx -> ctx.getEnvironment().setActiveProfiles("dev", "e2e"))
                .run(ctx -> {
                    assertThat(ctx).hasNotFailed();
                    assertThat(ZonedDateTime.now(ctx.getBean(Clock.class)).getHour()).isEqualTo(9);
                });
    }

    @Test
    void contextWithoutE2eUsesRealTime() {
        new ApplicationContextRunner()
                .withUserConfiguration(ClockConfig.class, PropsConfig.class)
                .withInitializer(ctx -> ctx.getEnvironment().setActiveProfiles("prod"))
                .run(ctx -> assertThat(Duration.between(Instant.now(), ctx.getBean(Clock.class).instant()).abs())
                        .isLessThan(Duration.ofSeconds(5)));
    }

    private static PrestaLabProperties properties(String zone) {
        return new PrestaLabProperties(zone, null, NONE, null);
    }

    @EnableConfigurationProperties(PrestaLabProperties.class)
    static class PropsConfig {}
}
