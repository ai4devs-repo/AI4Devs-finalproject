package co.prestalab.loans.entity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import co.prestalab.loans.domain.ClosureReason;
import co.prestalab.loans.domain.LoanStatus;
import java.time.LocalDate;
import java.time.LocalDateTime;
import org.junit.jupiter.api.Test;

/**
 * Invariantes de una sola fila de {@link Loan}, {@link LoanItem} y {@link LoanStatusHistory}: las mismas que los
 * {@code CHECK} de V4, para fallar antes de llegar a MySQL (la prueba contra la base esta en LoansMigrationIT).
 */
class LoanTest {

    private static final long STUDENT = 10L;
    private static final long STAFF = 20L;
    private static final LocalDate D = LocalDate.of(2031, 3, 10);

    @Test
    void requestStartsAsSolicitadoAndAllowsOneToSevenDays() {
        Loan oneDay = Loan.request(STUDENT, D, D);
        assertThat(oneDay.getStatus()).isEqualTo(LoanStatus.SOLICITADO);
        assertThat(oneDay.getStudentId()).isEqualTo(STUDENT);
        assertThat(Loan.request(STUDENT, D, D.plusDays(6)).getEndDate()).isEqualTo(D.plusDays(6));

        assertThatThrownBy(() -> Loan.request(STUDENT, D, D.minusDays(1))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Loan.request(STUDENT, D, D.plusDays(7))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Loan.request(null, D, D)).isInstanceOf(NullPointerException.class);
    }

    @Test
    void fullCycleSetsEveryMilestoneTruncatedToSeconds() {
        Loan loan = Loan.request(STUDENT, D, D);
        loan.approve(STAFF, at(D, 15, 1).plusNanos(900_000_000), at(D.plusDays(1), 10, 0));
        loan.deliver(STAFF, at(D.plusDays(1), 9, 59).plusSeconds(59).plusNanos(999_999_999));
        loan.markOverdue();
        loan.registerReturn(STAFF, at(D.plusDays(2), 8, 0));

        assertThat(loan.getStatus()).isEqualTo(LoanStatus.DEVUELTO);
        assertThat(loan.getApprovedAt()).isEqualTo(at(D, 15, 1));
        assertThat(loan.getDeliveredAt()).isEqualTo(at(D.plusDays(1), 9, 59).plusSeconds(59));
        assertThat(loan.getApprovedBy()).isEqualTo(STAFF);
        assertThat(loan.getDeliveredBy()).isEqualTo(STAFF);
        assertThat(loan.getReturnedBy()).isEqualTo(STAFF);
        assertThat(loan.getClosureReason()).isNull();
    }

    @Test
    void approvalRequiresSolicitadoNotAfterTheStartDayAndAValidDeadline() {
        assertThatThrownBy(() -> Loan.request(STUDENT, D, D).approve(STAFF, at(D.plusDays(1), 9, 0),
                at(D.plusDays(1), 11, 0))).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> Loan.request(STUDENT, D, D).approve(STAFF, at(D, 9, 0), at(D, 8, 0)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Loan.request(STUDENT, D, D).approve(STAFF, at(D.minusDays(2), 9, 0),
                at(D.minusDays(2), 11, 0))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Loan.request(STUDENT, D, D).approve(null, at(D, 9, 0), at(D, 11, 0)))
                .isInstanceOf(NullPointerException.class);

        Loan approved = approved();
        assertThatThrownBy(() -> approved.approve(STAFF, at(D, 9, 0), at(D, 11, 0)))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void deliveryOnlyWithinThePickupWindow() {
        assertThatThrownBy(() -> approved().deliver(STAFF, at(D, 10, 0))).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> approved().deliver(STAFF, at(D.minusDays(1), 16, 0)))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> Loan.request(STUDENT, D, D).deliver(STAFF, at(D, 9, 0)))
                .isInstanceOf(IllegalStateException.class);
        Loan loan = approved();
        loan.deliver(STAFF, at(D, 9, 59, 59));
        assertThat(loan.getStatus()).isEqualTo(LoanStatus.ENTREGADO);
    }

    @Test
    void returnFromEntregadoOrVencidoOnly() {
        Loan delivered = approved();
        delivered.deliver(STAFF, at(D, 9, 0));
        assertThatThrownBy(() -> delivered.registerReturn(STAFF, at(D, 8, 0)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> approved().registerReturn(STAFF, at(D, 12, 0)))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> approved().markOverdue()).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void manualRejectionNeedsATrimmedReasonOfTenToTwoHundredFiftyCharacters() {
        Loan loan = Loan.request(STUDENT, D, D);
        loan.rejectManually(STAFF, "  Equipo reservado  ", at(D, 12, 0));
        assertThat(loan.getStatus()).isEqualTo(LoanStatus.RECHAZADO);
        assertThat(loan.getClosureReason()).isEqualTo(ClosureReason.RECHAZO_MANUAL);
        assertThat(loan.getClosureNote()).isEqualTo("Equipo reservado");
        assertThat(loan.getClosedBy()).isEqualTo(STAFF);

        assertThatThrownBy(() -> Loan.request(STUDENT, D, D).rejectManually(STAFF, "   No      ", at(D, 12, 0)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Loan.request(STUDENT, D, D).rejectManually(STAFF, "x".repeat(251), at(D, 12, 0)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Loan.request(STUDENT, D, D).rejectManually(STAFF, "Equipo reservado",
                at(D.plusDays(1), 8, 0))).isInstanceOf(IllegalStateException.class);
        // Un APROBADO no se rechaza (RN-05a.1).
        assertThatThrownBy(() -> approved().rejectManually(STAFF, "Equipo reservado", at(D, 9, 0)))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void systemClosuresHaveNoActorAndRespectTheirWindow() {
        Loan unresolved = Loan.request(STUDENT, D, D);
        unresolved.closeUnresolved(at(D.plusDays(1), 0, 5));
        assertThat(unresolved.getClosureReason()).isEqualTo(ClosureReason.SIN_RESOLVER_A_TIEMPO);
        assertThat(unresolved.getClosedBy()).isNull();
        assertThatThrownBy(() -> Loan.request(STUDENT, D, D).closeUnresolved(at(D, 23, 59)))
                .isInstanceOf(IllegalStateException.class);

        Loan notPickedUp = approved();
        notPickedUp.closeNotPickedUp(at(D, 10, 0));
        assertThat(notPickedUp.getStatus()).isEqualTo(LoanStatus.RECHAZADO);
        assertThat(notPickedUp.getClosureReason()).isEqualTo(ClosureReason.NO_RECOGIDO);
        assertThatThrownBy(() -> approved().closeNotPickedUp(at(D, 9, 59, 59)))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> Loan.request(STUDENT, D, D).closeNotPickedUp(at(D, 11, 0)))
                .isInstanceOf(IllegalStateException.class);

        Loan retired = Loan.request(STUDENT, D, D);
        retired.rejectForRetiredEquipment(STAFF, at(D.minusDays(1), 15, 0));
        assertThat(retired.getClosureReason()).isEqualTo(ClosureReason.EQUIPO_DADO_DE_BAJA);
        assertThat(retired.getClosureNote()).isNull();
        assertThatThrownBy(() -> Loan.request(STUDENT, D, D).rejectForRetiredEquipment(null, at(D, 9, 0)))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void cancellationBeforeDeliveryWithOptionalNote() {
        Loan requested = Loan.request(STUDENT, D, D);
        requested.cancel(STUDENT, "   ", at(D, 23, 59, 59));
        assertThat(requested.getStatus()).isEqualTo(LoanStatus.CANCELADO);
        assertThat(requested.getClosureNote()).isNull();
        assertThat(requested.getClosedBy()).isEqualTo(STUDENT);

        Loan approved = approved();
        approved.cancel(STUDENT, "Ya no lo necesito", at(D, 9, 59, 59));
        assertThat(approved.getClosureNote()).isEqualTo("Ya no lo necesito");

        assertThatThrownBy(() -> Loan.request(STUDENT, D, D).cancel(STUDENT, null, at(D.plusDays(1), 0, 0)))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> approved().cancel(STUDENT, null, at(D, 10, 0)))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> approved().cancel(STUDENT, null, at(D.minusDays(1), 9, 0)))
                .isInstanceOf(IllegalArgumentException.class);
        Loan delivered = approved();
        delivered.deliver(STAFF, at(D, 9, 0));
        assertThatThrownBy(() -> delivered.cancel(STUDENT, null, at(D, 9, 30)))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void closureReasonsMapToTheirResultingStatus() {
        assertThat(ClosureReason.CANCELACION_USUARIO.resultingStatus()).isEqualTo(LoanStatus.CANCELADO);
        assertThat(ClosureReason.values()).filteredOn(r -> r != ClosureReason.CANCELACION_USUARIO)
                .allSatisfy(r -> assertThat(r.resultingStatus()).isEqualTo(LoanStatus.RECHAZADO));
        assertThat(ClosureReason.values()).filteredOn(ClosureReason::bySystem)
                .containsExactly(ClosureReason.NO_RECOGIDO, ClosureReason.SIN_RESOLVER_A_TIEMPO);
    }

    @Test
    void itemsNeedAtLeastOneUnitAndHistoryTruncatesTheInstant() {
        Loan loan = Loan.request(STUDENT, D, D);
        assertThat(LoanItem.of(loan, 7L, 1).getQuantity()).isEqualTo(1);
        assertThatThrownBy(() -> LoanItem.of(loan, 7L, 0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> LoanItem.of(loan, null, 1)).isInstanceOf(NullPointerException.class);

        // Prestamo sin guardar: sin id no se puede registrar historial.
        assertThatThrownBy(() -> LoanStatusHistory.record(loan, null, LoanStatus.SOLICITADO, STUDENT, at(D, 8, 0)))
                .isInstanceOf(NullPointerException.class);
    }

    private static Loan approved() {
        Loan loan = Loan.request(STUDENT, D, D.plusDays(1));
        loan.approve(STAFF, at(D.minusDays(1), 10, 0), at(D, 10, 0));
        return loan;
    }

    private static LocalDateTime at(LocalDate day, int hour, int minute) {
        return day.atTime(hour, minute);
    }

    private static LocalDateTime at(LocalDate day, int hour, int minute, int second) {
        return day.atTime(hour, minute, second);
    }
}
