package co.prestalab.loans.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.LocalTime;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** Horario de servicio de 8:00 AM a 5:00 PM con ambos extremos incluidos (RN-05a.10) y suma de horas de servicio. */
class ServiceCalendarTest {

    private static final ServiceCalendar CALENDAR = ServiceCalendar.DEFAULT;
    private static final Duration TWO_HOURS = Duration.ofHours(2);

    private static LocalDateTime at(int day, int hour, int minute) {
        return LocalDateTime.of(2026, 11, day, hour, minute);
    }

    @ParameterizedTest
    @CsvSource({"07:59,false", "08:00,true", "12:30,true", "17:00,true", "17:01,false", "23:59,false", "00:00,false"})
    void bothEndsOfTheServiceHoursAreIncluded(String time, boolean expected) {
        assertThat(CALENDAR.isWithinServiceHours(LocalTime.parse(time))).isEqualTo(expected);
    }

    @Test
    void justAfterFivePmWithSecondsIsOutside() {
        assertThat(CALENDAR.isWithinServiceHours(LocalTime.of(17, 0, 1))).isFalse();
        assertThat(CALENDAR.isWithinServiceHours(LocalTime.of(17, 0, 0))).isTrue();
    }

    @Test
    void twoHoursThatFitInTheDayAreAddedDirectly() {
        assertThat(CALENDAR.addServiceTime(at(10, 9, 0), TWO_HOURS)).isEqualTo(at(10, 11, 0));
        assertThat(CALENDAR.addServiceTime(at(10, 15, 0), TWO_HOURS)).isEqualTo(at(10, 17, 0));
    }

    @Test
    void whatDoesNotFitContinuesFromTheOpeningOfTheNextDay() {
        assertThat(CALENDAR.addServiceTime(at(10, 16, 0), TWO_HOURS)).isEqualTo(at(11, 9, 0));
        assertThat(CALENDAR.addServiceTime(at(10, 17, 0), TWO_HOURS)).isEqualTo(at(11, 10, 0));
        assertThat(CALENDAR.addServiceTime(at(10, 15, 1), TWO_HOURS)).isEqualTo(at(11, 8, 1));
    }

    @Test
    void anInstantBeforeOpeningCountsFromOpening() {
        assertThat(CALENDAR.addServiceTime(at(10, 6, 30), TWO_HOURS)).isEqualTo(at(10, 10, 0));
    }

    @Test
    void anInstantAfterClosingCountsFromTheNextOpening() {
        assertThat(CALENDAR.addServiceTime(at(10, 18, 0), TWO_HOURS)).isEqualTo(at(11, 10, 0));
    }

    @Test
    void aLongAmountSpansSeveralDays() {
        assertThat(CALENDAR.addServiceTime(at(10, 8, 0), Duration.ofHours(20))).isEqualTo(at(12, 10, 0));
    }

    @Test
    void aNegativeAmountOrAnInvalidScheduleIsRejected() {
        assertThatThrownBy(() -> CALENDAR.addServiceTime(at(10, 9, 0), Duration.ofHours(-1)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ServiceCalendar(LocalTime.of(17, 0), LocalTime.of(8, 0)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ServiceCalendar(null, LocalTime.of(8, 0)))
                .isInstanceOf(NullPointerException.class);
    }
}
