package co.prestalab.loans.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import co.prestalab.loans.repository.LoanRetentionRepository;
import co.prestalab.loans.repository.LoanRetentionRepository.HeldRow;
import co.prestalab.loans.repository.LoanRetentionRepository.RetainedRow;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/** Unidades retenidas y comprometidas (PLAB-57): hoy es el 15 de noviembre de 2026, 09:00 en Bogota. */
@ExtendWith(MockitoExtension.class)
class EquipmentUsageServiceImplTest {

    private static final ZoneId BOGOTA = ZoneId.of("America/Bogota");
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 11, 15, 9, 0);

    @Mock
    private LoanRetentionRepository retention;

    private EquipmentUsageServiceImpl service;

    @BeforeEach
    void setUp() {
        Clock clock = Clock.fixed(NOW.atZone(BOGOTA).toInstant(), BOGOTA);
        service = new EquipmentUsageServiceImpl(retention, clock);
    }

    private static LocalDate d(int day) {
        return LocalDate.of(2026, 11, day);
    }

    private record RetainedStub(Long getEquipmentId, Long getRetained) implements RetainedRow {}

    private record HeldStub(Long getEquipmentId, Integer getQuantity, String getStatus, LocalDate getStartDate,
            LocalDate getEndDate, LocalDateTime getPickupDeadline) implements HeldRow {}

    private static RetainedRow retained(long equipmentId, long units) {
        return new RetainedStub(equipmentId, units);
    }

    private static HeldRow held(long equipmentId, int quantity, String status, LocalDate start, LocalDate end,
            LocalDateTime deadline) {
        return new HeldStub(equipmentId, quantity, status, start, end, deadline);
    }

    // ---------------------------------------------------------------- retainedUnits

    @Test
    void retainedUnitsOfAPageAreAskedInOneQueryWithTheClockAndEveryIdGetsAnEntry() {
        when(retention.retainedUnits(anyCollection(), any(), any(), any(), any())).thenReturn(List.of(retained(2L, 1)));

        Map<Long, Integer> result = service.retainedUnits(List.of(1L, 2L, 3L), d(16), d(18));

        assertThat(result).containsEntry(1L, 0).containsEntry(2L, 1).containsEntry(3L, 0);
        ArgumentCaptor<java.util.Collection<Long>> ids = ArgumentCaptor.forClass(java.util.Collection.class);
        verify(retention).retainedUnits(ids.capture(), org.mockito.ArgumentMatchers.eq(d(16)),
                org.mockito.ArgumentMatchers.eq(d(18)), org.mockito.ArgumentMatchers.eq(NOW),
                org.mockito.ArgumentMatchers.eq(d(15)));
        assertThat(ids.getValue()).containsExactlyInAnyOrder(1L, 2L, 3L);
    }

    @Test
    void retainedUnitsOfASingleEquipmentUsesTheSameQuery() {
        when(retention.retainedUnits(anyCollection(), any(), any(), any(), any())).thenReturn(List.of(retained(7L, 2)));

        assertThat(service.retainedUnits(7L, d(16), d(16))).isEqualTo(2);
    }

    @Test
    void aSingleEquipmentWithoutRetentionsHasZero() {
        when(retention.retainedUnits(anyCollection(), any(), any(), any(), any())).thenReturn(List.of());

        assertThat(service.retainedUnits(7L, d(16), d(16))).isZero();
    }

    @Test
    void duplicateIdsAreAskedOnceAndNullIdsAreIgnored() {
        when(retention.retainedUnits(anyCollection(), any(), any(), any(), any())).thenReturn(List.of());

        Map<Long, Integer> result = service.retainedUnits(java.util.Arrays.asList(4L, 4L, null), d(16), d(16));

        assertThat(result).containsOnlyKeys(4L);
    }

    @Test
    void retainedUnitsWithoutIdsDoesNotQuery() {
        assertThat(service.retainedUnits(List.of(), d(16), d(18))).isEmpty();
        verifyNoInteractions(retention);
    }

    @Test
    void retainedUnitsRejectsAnInvertedOrMissingRange() {
        assertThatThrownBy(() -> service.retainedUnits(List.of(1L), d(18), d(16)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.retainedUnits(List.of(1L), null, d(16)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.retainedUnits(List.of(1L), d(16), null))
                .isInstanceOf(IllegalArgumentException.class);
        verifyNoInteractions(retention);
    }

    // ---------------------------------------------------------------- committedUnits

    @Test
    void committedUnitsWithoutLoansAreZeroForEveryId() {
        when(retention.heldFromToday(anyCollection(), any(), any())).thenReturn(List.of());

        assertThat(service.committedUnits(List.of(1L, 2L, 3L))).containsOnlyKeys(1L, 2L, 3L)
                .containsValues(0, 0, 0);
    }

    @Test
    void committedUnitsAreTheDailyPeakAcrossApprovedAndDeliveredLoansInOneQuery() {
        when(retention.heldFromToday(anyCollection(), any(), any())).thenReturn(List.of(
                // Equipo 1: APROBADO 2 uds del 16 al 17 + ENTREGADO abierto de 1 ud (fin el 13): pico 3.
                held(1L, 2, "APROBADO", d(16), d(17), LocalDateTime.of(2026, 11, 16, 10, 0)),
                held(1L, 1, "ENTREGADO", d(11), d(13), null),
                // Equipo 2: dos APROBADO que no coinciden: pico 4.
                held(2L, 4, "APROBADO", d(16), d(16), LocalDateTime.of(2026, 11, 16, 10, 0)),
                held(2L, 3, "APROBADO", d(20), d(20), LocalDateTime.of(2026, 11, 20, 10, 0))));

        Map<Long, Integer> committed = service.committedUnits(List.of(1L, 2L, 3L));

        assertThat(committed).containsEntry(1L, 3).containsEntry(2L, 4).containsEntry(3L, 0);
        verify(retention).heldFromToday(anyCollection(), org.mockito.ArgumentMatchers.eq(NOW),
                org.mockito.ArgumentMatchers.eq(d(15)));
    }

    @Test
    void anApprovedLoanWhoseDeadlineAlreadyPassedDoesNotCommitUnits() {
        // Defensa en profundidad: aunque la consulta lo devolviera, el rango de dominio dice que no retiene (A-12).
        when(retention.heldFromToday(anyCollection(), any(), any())).thenReturn(List.of(
                held(1L, 5, "APROBADO", d(15), d(15), LocalDateTime.of(2026, 11, 15, 9, 0))));

        assertThat(service.committedUnits(1L)).isZero();
    }

    @Test
    void anOvertimeApprovedLoanCommitsTheNextDayToo() {
        // 1 dia el 15, aprobado a las 5:00 PM: plazo el 16 a las 10:00 AM, comprometidas hoy y manana.
        when(retention.heldFromToday(anyCollection(), any(), any())).thenReturn(List.of(
                held(1L, 2, "APROBADO", d(15), d(15), LocalDateTime.of(2026, 11, 16, 10, 0))));

        assertThat(service.committedUnits(1L)).isEqualTo(2);
    }

    @Test
    void committedUnitsOfASingleEquipmentWithoutLoansIsZero() {
        when(retention.heldFromToday(anyCollection(), any(), any())).thenReturn(List.of());

        assertThat(service.committedUnits(9L)).isZero();
    }

    @Test
    void committedUnitsWithoutIdsDoNotQuery() {
        assertThat(service.committedUnits(List.of())).isEmpty();
        verify(retention, never()).heldFromToday(anyCollection(), any(), any());
    }
}
