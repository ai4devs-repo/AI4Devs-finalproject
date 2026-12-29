package co.prestalab.loans.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;
import java.time.LocalDateTime;
import org.junit.jupiter.api.Test;

/** Plazo de recogida (PA-26, RN-05a.12): regla general, aprobacion anticipada, tardia y excepcion de 1 dia. */
class PickupDeadlinePolicyTest {

    private static final PickupDeadlinePolicy POLICY = new PickupDeadlinePolicy(ServiceCalendar.DEFAULT);

    private static LocalDate d(int day) {
        return LocalDate.of(2026, 11, day);
    }

    private static LocalDateTime at(int day, int hour, int minute) {
        return LocalDateTime.of(2026, 11, day, hour, minute);
    }

    // ---------------------------------------------------------------- regla general (rango de varios dias)

    @Test
    void approvedTheSameDayItCountsTwoServiceHoursFromTheApproval() {
        assertThat(POLICY.deadline(d(10), d(12), at(10, 9, 30))).isEqualTo(at(10, 11, 30));
    }

    @Test
    void approvedBeforeTheStartDayItCountsFromEightAmOfTheStartDay() {
        assertThat(POLICY.deadline(d(12), d(14), at(10, 16, 45))).isEqualTo(at(12, 10, 0));
        assertThat(POLICY.deadline(d(11), d(13), at(10, 8, 0))).isEqualTo(at(11, 10, 0));
    }

    @Test
    void lateApprovalOnTheStartDayContinuesTheNextServiceDay() {
        assertThat(POLICY.deadline(d(10), d(12), at(10, 16, 0))).isEqualTo(at(11, 9, 0));
        assertThat(POLICY.deadline(d(10), d(12), at(10, 17, 0))).isEqualTo(at(11, 10, 0));
        assertThat(POLICY.deadline(d(10), d(12), at(10, 15, 0))).isEqualTo(at(10, 17, 0));
    }

    // ---------------------------------------------------------------- excepcion de 1 dia (escenarios 14, 15, 17, 18)

    @Test
    void oneDayLoanApprovedAtThreePmSharpKeepsTheGeneralRule() {
        assertThat(POLICY.deadline(d(10), d(10), at(10, 15, 0))).isEqualTo(at(10, 17, 0));
    }

    @Test
    void oneDayLoanApprovedAtThreeOhOneUsesTenAmOfTheNextDay() {
        assertThat(POLICY.deadline(d(10), d(10), at(10, 15, 1))).isEqualTo(at(11, 10, 0));
    }

    @Test
    void oneDayLoanApprovedAtFivePmUsesTenAmOfTheNextDay() {
        assertThat(POLICY.deadline(d(10), d(10), at(10, 17, 0))).isEqualTo(at(11, 10, 0));
    }

    @Test
    void oneDayLoanApprovedTheDayBeforeAfterThreePmStillCountsFromEightAmOfTheStartDay() {
        assertThat(POLICY.deadline(d(11), d(11), at(10, 16, 0))).isEqualTo(at(11, 10, 0));
        assertThat(POLICY.deadline(d(12), d(12), at(10, 16, 0))).isEqualTo(at(12, 10, 0));
    }

    @Test
    void theExceptionDoesNotApplyToLoansOfSeveralDays() {
        assertThat(POLICY.deadline(d(10), d(11), at(10, 15, 1))).isEqualTo(at(11, 8, 1));
    }

    @Test
    void theDeadlineMayPassTheEndDate() {
        assertThat(POLICY.deadline(d(10), d(10), at(10, 17, 0)).toLocalDate()).isAfter(d(10));
    }

    // ---------------------------------------------------------------- retencion si se aprobara ahora

    @Test
    void retentionOfAOneDayLoanApprovedAtFivePmCoversTheNextDay() {
        assertThat(POLICY.retentionIfApproved(d(10), d(10), at(10, 17, 0)))
                .isEqualTo(new RetentionRange(d(10), d(11)));
    }

    @Test
    void retentionOfAOneDayLoanApprovedAtThreePmEndsOnTheSameDay() {
        assertThat(POLICY.retentionIfApproved(d(10), d(10), at(10, 15, 0)))
                .isEqualTo(new RetentionRange(d(10), d(10)));
    }

    @Test
    void retentionKeepsTheEndDateWhenItIsLaterThanTheDeadlineDay() {
        assertThat(POLICY.retentionIfApproved(d(10), d(13), at(10, 17, 0)))
                .isEqualTo(new RetentionRange(d(10), d(13)));
    }

    // ---------------------------------------------------------------- errores

    @Test
    void approvingAfterTheStartDayIsAProgrammingError() {
        assertThatThrownBy(() -> POLICY.deadline(d(10), d(12), at(11, 9, 0)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void anEndDateBeforeTheStartDateIsRejected() {
        assertThatThrownBy(() -> POLICY.deadline(d(12), d(10), at(10, 9, 0)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void aCustomCalendarMovesTheWindow() {
        PickupDeadlinePolicy shifted = new PickupDeadlinePolicy(
                new ServiceCalendar(java.time.LocalTime.of(9, 0), java.time.LocalTime.of(18, 0)));
        assertThat(shifted.deadline(d(12), d(14), at(10, 9, 0))).isEqualTo(at(12, 11, 0));
    }
}
