package co.prestalab.loans.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import co.prestalab.loans.exception.InvalidLoanTransitionException;
import co.prestalab.shared.exception.ErrorCode;
import java.util.EnumSet;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.NullSource;

import static co.prestalab.loans.domain.LoanStatus.APROBADO;
import static co.prestalab.loans.domain.LoanStatus.CANCELADO;
import static co.prestalab.loans.domain.LoanStatus.DEVUELTO;
import static co.prestalab.loans.domain.LoanStatus.ENTREGADO;
import static co.prestalab.loans.domain.LoanStatus.RECHAZADO;
import static co.prestalab.loans.domain.LoanStatus.SOLICITADO;
import static co.prestalab.loans.domain.LoanStatus.VENCIDO;

/** Diagrama de estados completo: las 49 combinaciones origen-destino, la creacion y la coherencia del motivo. */
class LoanStateMachineTest {

    /** Unicas transiciones del diagrama (readme 3.1). */
    private static final Set<String> VALID = Set.of(
            "SOLICITADO>APROBADO", "SOLICITADO>RECHAZADO", "SOLICITADO>CANCELADO",
            "APROBADO>ENTREGADO", "APROBADO>RECHAZADO", "APROBADO>CANCELADO",
            "ENTREGADO>VENCIDO", "ENTREGADO>DEVUELTO",
            "VENCIDO>DEVUELTO");

    static Stream<Arguments> everyPair() {
        Stream.Builder<Arguments> pairs = Stream.builder();
        for (LoanStatus from : LoanStatus.values()) {
            for (LoanStatus to : LoanStatus.values()) {
                pairs.add(Arguments.of(from, to, VALID.contains(from + ">" + to)));
            }
        }
        return pairs.build();
    }

    @ParameterizedTest(name = "{0} -> {1} valido={2}")
    @MethodSource("everyPair")
    void onlyTheTransitionsOfTheDiagramAreValid(LoanStatus from, LoanStatus to, boolean expected) {
        assertThat(LoanStateMachine.isValid(from, to)).isEqualTo(expected);
        assertThat(LoanStateMachine.successors(from).contains(to)).isEqualTo(expected);
    }

    @Test
    void thereAreExactlyNineTransitions() {
        int total = 0;
        for (LoanStatus status : LoanStatus.values()) {
            total += LoanStateMachine.successors(status).size();
        }
        assertThat(total).isEqualTo(VALID.size()).isEqualTo(9);
    }

    @Test
    void creationOnlyBornsAsSolicitado() {
        for (LoanStatus to : LoanStatus.values()) {
            assertThat(LoanStateMachine.isValid(null, to)).isEqualTo(to == SOLICITADO);
        }
        assertThat(LoanStateMachine.isValid(SOLICITADO, null)).isFalse();
        assertThat(LoanStateMachine.isValid(null, null)).isFalse();
        assertThat(LoanStateMachine.isValid(null, SOLICITADO, null)).isTrue();
        assertThat(LoanStateMachine.isValid(null, SOLICITADO, ClosureReason.RECHAZO_MANUAL)).isFalse();
    }

    @Test
    void finalStatesAdmitNoTransition() {
        assertThat(EnumSet.allOf(LoanStatus.class).stream().filter(LoanStateMachine::isFinal))
                .containsExactlyInAnyOrder(RECHAZADO, CANCELADO, DEVUELTO);
        for (LoanStatus status : EnumSet.of(RECHAZADO, CANCELADO, DEVUELTO)) {
            assertThat(LoanStateMachine.successors(status)).isEmpty();
        }
    }

    @Test
    void inProgressStatesAreTheOnesThatCountForTheLimitOfThree() {
        assertThat(EnumSet.allOf(LoanStatus.class).stream().filter(LoanStateMachine::isInProgress))
                .containsExactlyInAnyOrder(SOLICITADO, APROBADO, ENTREGADO, VENCIDO);
    }

    @Test
    void successorsReturnsACopyThatCannotCorruptTheDiagram() {
        LoanStateMachine.successors(SOLICITADO).clear();

        assertThat(LoanStateMachine.successors(SOLICITADO)).containsExactlyInAnyOrder(APROBADO, RECHAZADO, CANCELADO);
    }

    // ---------------------------------------------------------------- motivo de cierre

    @Test
    void aRejectionFromSolicitadoAcceptsEveryRejectionReasonExceptNotPickedUp() {
        assertThat(LoanStateMachine.isValid(SOLICITADO, RECHAZADO, ClosureReason.RECHAZO_MANUAL)).isTrue();
        assertThat(LoanStateMachine.isValid(SOLICITADO, RECHAZADO, ClosureReason.SIN_RESOLVER_A_TIEMPO)).isTrue();
        assertThat(LoanStateMachine.isValid(SOLICITADO, RECHAZADO, ClosureReason.EQUIPO_DADO_DE_BAJA)).isTrue();
        assertThat(LoanStateMachine.isValid(SOLICITADO, RECHAZADO, ClosureReason.NO_RECOGIDO)).isFalse();
        assertThat(LoanStateMachine.isValid(SOLICITADO, RECHAZADO, ClosureReason.CANCELACION_USUARIO)).isFalse();
        assertThat(LoanStateMachine.isValid(SOLICITADO, RECHAZADO, null)).isFalse();
    }

    @Test
    void anApprovedLoanIsOnlyRejectedByTheSystemAsNotPickedUp() {
        assertThat(LoanStateMachine.isValid(APROBADO, RECHAZADO, ClosureReason.NO_RECOGIDO)).isTrue();
        for (ClosureReason reason : EnumSet.complementOf(EnumSet.of(ClosureReason.NO_RECOGIDO))) {
            assertThat(LoanStateMachine.isValid(APROBADO, RECHAZADO, reason)).as(reason.name()).isFalse();
        }
        assertThat(LoanStateMachine.isValid(APROBADO, RECHAZADO, null)).isFalse();
    }

    @Test
    void aCancellationNeedsTheUserCancellationReason() {
        assertThat(LoanStateMachine.isValid(SOLICITADO, CANCELADO, ClosureReason.CANCELACION_USUARIO)).isTrue();
        assertThat(LoanStateMachine.isValid(APROBADO, CANCELADO, ClosureReason.CANCELACION_USUARIO)).isTrue();
        assertThat(LoanStateMachine.isValid(APROBADO, CANCELADO, ClosureReason.RECHAZO_MANUAL)).isFalse();
        assertThat(LoanStateMachine.isValid(SOLICITADO, CANCELADO, null)).isFalse();
    }

    @ParameterizedTest
    @EnumSource(value = LoanStatus.class, names = {"APROBADO", "ENTREGADO", "VENCIDO", "DEVUELTO"})
    void theRestOfTheTargetsCarryNoClosureReason(LoanStatus to) {
        for (LoanStatus from : LoanStatus.values()) {
            if (LoanStateMachine.isValid(from, to)) {
                assertThat(LoanStateMachine.isValid(from, to, null)).as(from + ">" + to).isTrue();
                assertThat(LoanStateMachine.isValid(from, to, ClosureReason.RECHAZO_MANUAL)).as(from + ">" + to)
                        .isFalse();
            }
        }
    }

    @Test
    void anInvalidTransitionIsNeverValidWhateverTheReason() {
        for (ClosureReason reason : ClosureReason.values()) {
            assertThat(LoanStateMachine.isValid(DEVUELTO, RECHAZADO, reason)).isFalse();
            assertThat(LoanStateMachine.isValid(ENTREGADO, CANCELADO, reason)).isFalse();
        }
    }

    // ---------------------------------------------------------------- rechazo con el mensaje de la historia

    static Stream<Arguments> rejections() {
        return Stream.of(
                Arguments.of(APROBADO, APROBADO, ErrorCode.LOAN_NOT_PENDING),
                Arguments.of(RECHAZADO, APROBADO, ErrorCode.LOAN_NOT_PENDING),
                Arguments.of(ENTREGADO, RECHAZADO, ErrorCode.LOAN_NOT_PENDING),
                Arguments.of(SOLICITADO, ENTREGADO, ErrorCode.LOAN_NOT_APPROVED),
                Arguments.of(DEVUELTO, ENTREGADO, ErrorCode.LOAN_NOT_APPROVED),
                Arguments.of(SOLICITADO, DEVUELTO, ErrorCode.LOAN_NOT_DELIVERED),
                Arguments.of(APROBADO, DEVUELTO, ErrorCode.LOAN_NOT_DELIVERED),
                Arguments.of(DEVUELTO, DEVUELTO, ErrorCode.LOAN_NOT_DELIVERED),
                Arguments.of(SOLICITADO, VENCIDO, ErrorCode.LOAN_NOT_DELIVERED),
                Arguments.of(ENTREGADO, CANCELADO, ErrorCode.LOAN_ALREADY_DELIVERED),
                Arguments.of(VENCIDO, CANCELADO, ErrorCode.LOAN_NOT_CANCELLABLE),
                Arguments.of(DEVUELTO, CANCELADO, ErrorCode.LOAN_NOT_CANCELLABLE),
                Arguments.of(RECHAZADO, CANCELADO, ErrorCode.LOAN_NOT_CANCELLABLE),
                Arguments.of(CANCELADO, CANCELADO, ErrorCode.LOAN_NOT_CANCELLABLE));
    }

    @ParameterizedTest(name = "{0} -> {1} responde {2}")
    @MethodSource("rejections")
    void requireValidRejectsWithTheMessageOfTheStory(LoanStatus from, LoanStatus to, ErrorCode expected) {
        assertThatThrownBy(() -> LoanStateMachine.requireValid(from, to, null))
                .isInstanceOfSatisfying(InvalidLoanTransitionException.class, ex -> {
                    assertThat(ex.getCode()).isEqualTo(expected);
                    assertThat(ex.getMessage()).isEqualTo(expected.template());
                });
    }

    @Test
    void requireValidAcceptsEveryValidTransitionWithItsReason() {
        LoanStateMachine.requireValid(null, SOLICITADO, null);
        LoanStateMachine.requireValid(SOLICITADO, APROBADO, null);
        LoanStateMachine.requireValid(SOLICITADO, RECHAZADO, ClosureReason.RECHAZO_MANUAL);
        LoanStateMachine.requireValid(SOLICITADO, CANCELADO, ClosureReason.CANCELACION_USUARIO);
        LoanStateMachine.requireValid(APROBADO, ENTREGADO, null);
        LoanStateMachine.requireValid(APROBADO, RECHAZADO, ClosureReason.NO_RECOGIDO);
        LoanStateMachine.requireValid(APROBADO, CANCELADO, ClosureReason.CANCELACION_USUARIO);
        LoanStateMachine.requireValid(ENTREGADO, VENCIDO, null);
        LoanStateMachine.requireValid(ENTREGADO, DEVUELTO, null);
        LoanStateMachine.requireValid(VENCIDO, DEVUELTO, null);
    }

    @Test
    void requireValidTreatsAnIncoherentReasonAsAProgrammingError() {
        assertThatThrownBy(() -> LoanStateMachine.requireValid(SOLICITADO, RECHAZADO, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> LoanStateMachine.requireValid(APROBADO, RECHAZADO, ClosureReason.RECHAZO_MANUAL))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> LoanStateMachine.requireValid(SOLICITADO, APROBADO, ClosureReason.RECHAZO_MANUAL))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest
    @NullSource
    void nullArgumentsAreRejected(LoanStatus nothing) {
        assertThatThrownBy(() -> LoanStateMachine.successors(nothing)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> LoanStateMachine.isFinal(nothing)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> LoanStateMachine.isInProgress(nothing)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> LoanStateMachine.requireValid(SOLICITADO, nothing, null))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
