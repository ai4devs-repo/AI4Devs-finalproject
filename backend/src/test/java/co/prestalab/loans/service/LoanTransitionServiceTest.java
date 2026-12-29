package co.prestalab.loans.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import co.prestalab.loans.api.event.LoanStatusChangedEvent;
import co.prestalab.loans.domain.LoanStatus;
import co.prestalab.loans.entity.Loan;
import co.prestalab.loans.entity.LoanStatusHistory;
import co.prestalab.loans.exception.InvalidLoanTransitionException;
import co.prestalab.loans.repository.LoanRepository;
import co.prestalab.loans.repository.LoanStatusHistoryRepository;
import co.prestalab.shared.exception.ConcurrentModificationException;
import jakarta.persistence.EntityManager;
import java.util.Optional;
import co.prestalab.shared.exception.ErrorCode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(MockitoExtension.class)
class LoanTransitionServiceTest {

    private static final LocalDate D = LocalDate.of(2026, 11, 12);
    private static final LocalDateTime AT = LocalDateTime.of(2026, 11, 10, 9, 0, 0, 800_000_000);

    @Mock
    private LoanStatusHistoryRepository history;
    @Mock
    private ApplicationEventPublisher events;
    @Mock
    private LoanRepository loans;
    @Mock
    private EntityManager entityManager;

    private LoanTransitionService service;

    @BeforeEach
    void setUp() {
        service = new LoanTransitionService(history, events, loans, entityManager);
    }

    private static Loan loan() {
        Loan loan = Loan.request(15L, D, D.plusDays(1));
        ReflectionTestUtils.setField(loan, "id", 154L);
        return loan;
    }

    private void echoSave() {
        when(history.save(any(LoanStatusHistory.class))).thenAnswer(call -> call.getArgument(0));
    }

    @Test
    void creationInsertsTheNullToSolicitadoRowAndPublishesTheEvent() {
        echoSave();

        LoanStatusHistory entry = service.recordCreation(loan(), 15L, AT);

        assertThat(entry.getLoanId()).isEqualTo(154L);
        assertThat(entry.getFromStatus()).isNull();
        assertThat(entry.getToStatus()).isEqualTo(LoanStatus.SOLICITADO);
        assertThat(entry.getChangedBy()).isEqualTo(15L);
        assertThat(entry.getChangedAt()).isEqualTo(AT.withNano(0));
        ArgumentCaptor<LoanStatusChangedEvent> event = ArgumentCaptor.forClass(LoanStatusChangedEvent.class);
        verify(events).publishEvent(event.capture());
        assertThat(event.getValue()).isEqualTo(new LoanStatusChangedEvent(154L, 15L, null, "SOLICITADO", null, 15L,
                AT.withNano(0), null));
    }

    @Test
    void aTransitionRecordsTheStateTheEntityLeftAndTheActor() {
        echoSave();
        Loan loan = loan();
        loan.approve(3L, D.atTime(9, 0), D.atTime(11, 0));

        LoanStatusHistory entry = service.recordTransition(loan, LoanStatus.SOLICITADO, 3L, AT);

        assertThat(entry.getFromStatus()).isEqualTo(LoanStatus.SOLICITADO);
        assertThat(entry.getToStatus()).isEqualTo(LoanStatus.APROBADO);
        ArgumentCaptor<LoanStatusChangedEvent> event = ArgumentCaptor.forClass(LoanStatusChangedEvent.class);
        verify(events).publishEvent(event.capture());
        assertThat(event.getValue().fromStatus()).isEqualTo("SOLICITADO");
        assertThat(event.getValue().toStatus()).isEqualTo("APROBADO");
        assertThat(event.getValue().actorId()).isEqualTo(3L);
    }

    @Test
    void aSystemClosureCarriesTheReasonAndNoActor() {
        echoSave();
        Loan loan = loan();
        loan.closeUnresolved(D.plusDays(1).atTime(0, 5));

        service.recordTransition(loan, LoanStatus.SOLICITADO, null, D.plusDays(1).atTime(0, 5));

        ArgumentCaptor<LoanStatusChangedEvent> event = ArgumentCaptor.forClass(LoanStatusChangedEvent.class);
        verify(events).publishEvent(event.capture());
        assertThat(event.getValue().toStatus()).isEqualTo("RECHAZADO");
        assertThat(event.getValue().closureReason()).isEqualTo("SIN_RESOLVER_A_TIEMPO");
        assertThat(event.getValue().actorId()).isNull();
    }

    @Test
    void aTransitionNotInTheDiagramIsRejectedWithoutWritingOrPublishing() {
        Loan loan = loan();

        assertThatThrownBy(() -> service.recordTransition(loan, LoanStatus.DEVUELTO, 3L, AT))
                .isInstanceOfSatisfying(InvalidLoanTransitionException.class,
                        ex -> assertThat(ex.getCode()).isEqualTo(ErrorCode.LOAN_NOT_PENDING));

        verify(history, never()).save(any());
        verifyNoInteractions(events);
    }

    @Test
    void recordTransitionRequiresTheOriginState() {
        assertThatThrownBy(() -> service.recordTransition(loan(), null, 3L, AT))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void creationOfALoanThatIsNotSolicitadoIsRejected() {
        Loan loan = loan();
        loan.approve(3L, D.atTime(9, 0), D.atTime(11, 0));

        assertThatThrownBy(() -> service.recordCreation(loan, 15L, AT))
                .isInstanceOf(InvalidLoanTransitionException.class);
        verifyNoInteractions(events);
    }

    // ---------------------------------------------------------------- commitTransition

    @Test
    void commitTransitionWritesTheConditionalUpdateThenTheHistoryAndTheEvent() {
        echoSave();
        Loan changed = loan();
        changed.approve(3L, D.atTime(9, 0), D.atTime(11, 0));
        Loan stored = loan();
        stored.approve(3L, D.atTime(9, 0), D.atTime(11, 0));
        when(loans.applyTransition(any())).thenReturn(1);
        when(loans.findByIdAndDeletedAtIsNull(154L)).thenReturn(Optional.of(stored));

        Loan result = service.commitTransition(changed, LoanStatus.SOLICITADO, 3L, AT);

        assertThat(result).isSameAs(stored);
        ArgumentCaptor<LoanRepository.TransitionValues> values = ArgumentCaptor.forClass(LoanRepository.TransitionValues.class);
        InOrder order = inOrder(entityManager, loans, history, events);
        order.verify(entityManager).detach(changed);
        order.verify(loans).applyTransition(values.capture());
        order.verify(history).save(any(LoanStatusHistory.class));
        order.verify(events).publishEvent(any(LoanStatusChangedEvent.class));
        assertThat(values.getValue().id()).isEqualTo(154L);
        assertThat(values.getValue().expectedStatus()).isEqualTo(LoanStatus.SOLICITADO);
        assertThat(values.getValue().status()).isEqualTo(LoanStatus.APROBADO);
        assertThat(values.getValue().approvedBy()).isEqualTo(3L);
        assertThat(values.getValue().pickupDeadline()).isEqualTo(D.atTime(11, 0));
        assertThat(values.getValue().updatedAt()).isEqualTo(AT);
    }

    @Test
    void commitTransitionRespondsConcurrentModificationWhenNoRowMatchesTheExpectedStatus() {
        Loan changed = loan();
        changed.approve(3L, D.atTime(9, 0), D.atTime(11, 0));
        when(loans.applyTransition(any())).thenReturn(0);

        assertThatThrownBy(() -> service.commitTransition(changed, LoanStatus.SOLICITADO, 3L, AT))
                .isInstanceOf(ConcurrentModificationException.class);

        verify(history, never()).save(any());
        verifyNoInteractions(events);
    }

    @Test
    void commitTransitionRejectsATransitionNotInTheDiagramBeforeTouchingTheDatabase() {
        Loan changed = loan();
        changed.approve(3L, D.atTime(9, 0), D.atTime(11, 0));

        assertThatThrownBy(() -> service.commitTransition(changed, LoanStatus.DEVUELTO, 3L, AT))
                .isInstanceOf(InvalidLoanTransitionException.class);

        verifyNoInteractions(loans, events);
    }

    @Test
    void commitTransitionRequiresTheOriginState() {
        assertThatThrownBy(() -> service.commitTransition(loan(), null, 3L, AT))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
