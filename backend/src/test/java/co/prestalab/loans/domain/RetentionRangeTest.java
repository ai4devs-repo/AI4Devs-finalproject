package co.prestalab.loans.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import co.prestalab.loans.domain.RetentionRange.Held;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/** Rango efectivo de retencion (PA-28, RN-03.2): hoy es el 15 de noviembre de 2026 salvo que se indique. */
class RetentionRangeTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 11, 15, 9, 0);
    private static final LocalDate TODAY = NOW.toLocalDate();

    private static LocalDate d(int day) {
        return LocalDate.of(2026, 11, day);
    }

    private static LocalDateTime at(int day, int hour, int minute) {
        return LocalDateTime.of(2026, 11, day, hour, minute);
    }

    // ---------------------------------------------------------------- APROBADO

    @Test
    void anApprovedLoanRetainsFromItsStartToItsEndWhenThePickupDeadlineIsInsideIt() {
        RetentionRange range = RetentionRange.approved(d(10), d(12), at(10, 10, 0));

        assertThat(range.start()).isEqualTo(d(10));
        assertThat(range.end()).isEqualTo(d(12));
        assertThat(range.isOpenEnded()).isFalse();
    }

    @Test
    void anApprovedOneDayLoanApprovedAtFivePmRetainsTheNextDayToo() {
        // Escenario 4c de HU-03: del 10 al 10, aprobado a las 5:00 PM del 10, plazo hasta las 10:00 AM del 11.
        RetentionRange range = RetentionRange.approved(d(10), d(10), at(11, 10, 0));

        assertThat(range).isEqualTo(new RetentionRange(d(10), d(11)));
        assertThat(range.overlaps(d(11), d(11))).isTrue();
        assertThat(range.overlaps(d(12), d(12))).isFalse();
    }

    @Test
    void theOneDayRuleAtThreePmExactlyKeepsTheDeadlineTheSameDay() {
        // 3:00 PM exactas: plazo hasta las 5:00 PM del mismo dia (PA-26); no retiene el dia siguiente.
        RetentionRange range = RetentionRange.approved(d(10), d(10), at(10, 17, 0));

        assertThat(range).isEqualTo(new RetentionRange(d(10), d(10)));
        assertThat(range.contains(d(11))).isFalse();
    }

    @Test
    void theOneDayRuleAtThreeOhOnePmReachesTheNextDayAtTenAm() {
        // 3:01 PM: plazo hasta las 10:00 AM del dia siguiente; retiene el 10 y el 11.
        RetentionRange range = RetentionRange.approved(d(10), d(10), at(11, 10, 0));

        assertThat(range.contains(d(10))).isTrue();
        assertThat(range.contains(d(11))).isTrue();
        assertThat(range.contains(d(12))).isFalse();
    }

    @Test
    void aLateApprovedPickupDeadlineBeforeTheEndDateDoesNotShortenTheRange() {
        // Plazo el 11 pero fecha fin el 14: gana la posterior.
        assertThat(RetentionRange.approved(d(10), d(14), at(11, 10, 0))).isEqualTo(new RetentionRange(d(10), d(14)));
    }

    @Test
    void theDeadlineDayBeyondTheEndDateWinsEvenWhenTheDeadlineIsMidnightAfterTheEnd() {
        assertThat(RetentionRange.approved(d(10), d(12), at(13, 9, 0))).isEqualTo(new RetentionRange(d(10), d(13)));
    }

    @Test
    void anApprovedLoanWithAnExpiredPickupDeadlineDoesNotRetain() {
        // A-12: el plazo vencio (<= ahora) aunque el cierre automatico aun no haya corrido.
        assertThat(RetentionRange.of(LoanStatus.APROBADO, d(15), d(16), NOW, NOW)).isEmpty();
        assertThat(RetentionRange.of(LoanStatus.APROBADO, d(14), d(14), at(15, 8, 59), NOW)).isEmpty();
    }

    @Test
    void anApprovedLoanOneMinuteBeforeItsDeadlineStillRetains() {
        Optional<RetentionRange> range = RetentionRange.of(LoanStatus.APROBADO, d(15), d(15), at(15, 9, 1), NOW);

        assertThat(range).contains(new RetentionRange(d(15), d(15)));
    }

    @Test
    void anApprovedLoanWithoutADeadlineDoesNotRetain() {
        assertThat(RetentionRange.of(LoanStatus.APROBADO, d(15), d(16), null, NOW)).isEmpty();
    }

    // ---------------------------------------------------------------- ENTREGADO y VENCIDO

    @ParameterizedTest
    @EnumSource(value = LoanStatus.class, names = {"ENTREGADO", "VENCIDO"})
    void aDeliveredLoanWithinItsRangeRetainsExactlyItsRange(LoanStatus status) {
        assertThat(RetentionRange.of(status, d(14), d(17), at(14, 10, 0), NOW))
                .contains(new RetentionRange(d(14), d(17)));
    }

    @ParameterizedTest
    @EnumSource(value = LoanStatus.class, names = {"ENTREGADO", "VENCIDO"})
    void aDeliveredLoanWhoseEndDatePassedRetainsEveryDayFromTodayOn(LoanStatus status) {
        // Escenario 4 de HU-03: fin el 13 sin devolver, hoy el 15: el rango del 16 al 18 queda cubierto.
        RetentionRange range = RetentionRange.of(status, d(11), d(13), null, NOW).orElseThrow();

        assertThat(range.isOpenEnded()).isTrue();
        assertThat(range.end()).isNull();
        assertThat(range.overlaps(d(16), d(18))).isTrue();
        assertThat(range.overlaps(d(15), d(15))).isTrue();
        assertThat(range.contains(d(30))).isTrue();
    }

    @Test
    void aDeliveredLoanEndingTodayIsNotOpenEndedYet() {
        RetentionRange range = RetentionRange.delivered(d(13), d(15), TODAY);

        assertThat(range.isOpenEnded()).isFalse();
        assertThat(range.overlaps(d(16), d(18))).isFalse();
    }

    @Test
    void aDeliveredLoanEndingYesterdayIsOpenEnded() {
        assertThat(RetentionRange.delivered(d(13), d(14), TODAY).isOpenEnded()).isTrue();
    }

    @ParameterizedTest
    @EnumSource(value = LoanStatus.class, names = {"SOLICITADO", "RECHAZADO", "CANCELADO", "DEVUELTO"})
    void theOtherStatusesNeverRetain(LoanStatus status) {
        assertThat(RetentionRange.of(status, d(15), d(16), at(15, 10, 0), NOW)).isEmpty();
    }

    // ---------------------------------------------------------------- cruce de rangos

    @Test
    void rangesSharingASingleDayOverlap() {
        // Escenario 2 de HU-03: un prestamo del 8 al 12 y una consulta del 12 al 14 se cruzan.
        RetentionRange range = new RetentionRange(d(8), d(12));

        assertThat(range.overlaps(d(12), d(14))).isTrue();
        assertThat(range.overlaps(d(13), d(14))).isFalse();
        assertThat(range.overlaps(d(1), d(8))).isTrue();
        assertThat(range.overlaps(d(1), d(7))).isFalse();
    }

    @Test
    void scenarioOneOverlapsTheEleventhToTheThirteenthWithALoanFromTenToTwelve() {
        assertThat(new RetentionRange(d(10), d(12)).overlaps(d(11), d(13))).isTrue();
    }

    @Test
    void anOpenEndedRangeOverlapsEverythingFromItsStartOn() {
        RetentionRange range = new RetentionRange(d(10), null);

        assertThat(range.overlaps(d(1), d(9))).isFalse();
        assertThat(range.overlaps(d(1), d(10))).isTrue();
        assertThat(range.overlaps(d(25), d(30))).isTrue();
    }

    @Test
    void anInvertedQueryRangeIsRejected() {
        assertThatThrownBy(() -> new RetentionRange(d(8), d(12)).overlaps(d(14), d(12)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void aRangeCannotEndBeforeItStarts() {
        assertThatThrownBy(() -> new RetentionRange(d(12), d(8))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new RetentionRange(null, d(8))).isInstanceOf(NullPointerException.class);
    }

    @Test
    void containsIncludesBothEnds() {
        RetentionRange range = new RetentionRange(d(10), d(12));

        assertThat(range.contains(d(9))).isFalse();
        assertThat(range.contains(d(10))).isTrue();
        assertThat(range.contains(d(12))).isTrue();
        assertThat(range.contains(d(13))).isFalse();
    }

    @Test
    void approvedAndDeliveredRejectNullsAndAnEmptyStatusIsRejected() {
        assertThatThrownBy(() -> RetentionRange.approved(d(10), d(10), null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> RetentionRange.delivered(d(10), null, TODAY)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> RetentionRange.of(null, d(10), d(10), null, NOW))
                .isInstanceOf(NullPointerException.class);
    }

    // ---------------------------------------------------------------- unidades comprometidas (pico)

    @Test
    void peakWithoutLoansIsZero() {
        assertThat(RetentionRange.peakUnits(List.of(), TODAY)).isZero();
    }

    @Test
    void peakIsTheMostUnitsHeldOnTheSameDayNotTheSum() {
        // 2 unidades del 16 al 17 y 3 del 18 al 19: nunca coinciden, el maximo es 3 (no 5).
        List<Held> held = List.of(new Held(new RetentionRange(d(16), d(17)), 2),
                new Held(new RetentionRange(d(18), d(19)), 3));

        assertThat(RetentionRange.peakUnits(held, TODAY)).isEqualTo(3);
    }

    @Test
    void peakAddsLoansThatShareAtLeastOneDay() {
        List<Held> held = List.of(new Held(new RetentionRange(d(16), d(18)), 2),
                new Held(new RetentionRange(d(18), d(19)), 3));

        assertThat(RetentionRange.peakUnits(held, TODAY)).isEqualTo(5);
    }

    @Test
    void aRangeEndingTheDayBeforeAnotherStartsDoesNotAddUp() {
        List<Held> held = List.of(new Held(new RetentionRange(d(16), d(17)), 2),
                new Held(new RetentionRange(d(18), d(18)), 4));

        assertThat(RetentionRange.peakUnits(held, TODAY)).isEqualTo(4);
    }

    @Test
    void peakIgnoresDaysBeforeToday() {
        // 4 unidades hasta el 14 (ayer) no cuentan; las 1 unidad del 14 al 16 si, desde hoy.
        List<Held> held = List.of(new Held(new RetentionRange(d(10), d(14)), 4),
                new Held(new RetentionRange(d(14), d(16)), 1));

        assertThat(RetentionRange.peakUnits(held, TODAY)).isEqualTo(1);
    }

    @Test
    void aLoanEndedBeforeTodayHoldsNothing() {
        assertThat(RetentionRange.peakUnits(List.of(new Held(new RetentionRange(d(1), d(14)), 9)), TODAY)).isZero();
    }

    @Test
    void anOpenEndedLoanCountsFromTodayAndAddsToEveryLaterRange() {
        // ENTREGADO con fin el 13 (2 unidades, abierto) mas un APROBADO del 20 al 21 (1 unidad): pico 3.
        List<Held> held = List.of(new Held(new RetentionRange(d(11), null), 2),
                new Held(new RetentionRange(d(20), d(21)), 1));

        assertThat(RetentionRange.peakUnits(held, TODAY)).isEqualTo(3);
    }

    @Test
    void aLoanStartingTodayCountsFromTodayAndOneEndingTodayCountsToo() {
        List<Held> held = List.of(new Held(new RetentionRange(d(13), d(15)), 2),
                new Held(new RetentionRange(d(15), d(15)), 1));

        assertThat(RetentionRange.peakUnits(held, TODAY)).isEqualTo(3);
    }

    @Test
    void heldRequiresAPositiveQuantityAndARange() {
        assertThatThrownBy(() -> new Held(new RetentionRange(d(1), d(2)), 0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Held(null, 1)).isInstanceOf(NullPointerException.class);
    }
}
