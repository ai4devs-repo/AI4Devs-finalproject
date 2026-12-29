package co.prestalab.loans.seed;

import static org.assertj.core.api.Assertions.assertThat;

import co.prestalab.loans.domain.PickupDeadlinePolicy;
import co.prestalab.loans.domain.ServiceCalendar;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;

/** Reglas puras del sembrador de prestamos de demostracion (la siembra completa se prueba en DemoLoansSeederIT). */
class DemoLoansSeederTest {

    private static final ServiceCalendar CALENDAR = ServiceCalendar.DEFAULT;
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 29);

    static Stream<Arguments> startups() {
        return Stream.of(
                // hora de arranque, aprobacion esperada
                Arguments.of(LocalTime.of(0, 3), TODAY.minusDays(1).atTime(10, 0)),
                Arguments.of(LocalTime.of(7, 59, 59), TODAY.minusDays(1).atTime(10, 0)),
                Arguments.of(LocalTime.of(8, 0), TODAY.atTime(8, 0)),
                Arguments.of(LocalTime.of(12, 30, 15), TODAY.atTime(12, 30, 15)),
                Arguments.of(LocalTime.of(17, 0), TODAY.atTime(17, 0)),
                Arguments.of(LocalTime.of(17, 0, 1), TODAY.atTime(17, 0)),
                Arguments.of(LocalTime.of(23, 59), TODAY.atTime(17, 0)));
    }

    @ParameterizedTest
    @MethodSource("startups")
    void approvalMomentIsNeverInTheFutureAndGivesAPickupDeadlineAfterStartup(LocalTime startup, LocalDateTime expected) {
        LocalDateTime now = TODAY.atTime(startup);

        LocalDateTime approvedAt = DemoLoansSeeder.approvalMoment(now, CALENDAR);
        LocalDateTime deadline = new PickupDeadlinePolicy(CALENDAR).deadline(TODAY, TODAY.plusDays(2), approvedAt);

        assertThat(approvedAt).isEqualTo(expected).isBeforeOrEqualTo(now);
        assertThat(deadline).isAfter(now);
    }

    @Test
    void theSeederRunsWithDevOrDemoButNotWithProdAlone() {
        assertThat(registeredWith("prod")).isFalse();
        assertThat(registeredWith("prod", "demo")).isTrue();
        assertThat(registeredWith("dev")).isFalse();
        assertThat(registeredWith("dev", "demo")).isTrue();
    }

    private static boolean registeredWith(String... profiles) {
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
            context.getEnvironment().setActiveProfiles(profiles);
            context.register(DemoLoansSeeder.class);
            return context.getBeanDefinitionNames().length > 0
                    && java.util.Arrays.stream(context.getBeanDefinitionNames())
                            .anyMatch(name -> name.toLowerCase().contains("demoloansseeder"));
        }
    }
}
