package co.prestalab.notifications.event;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import co.prestalab.loans.api.event.LoanStatusChangedEvent;
import co.prestalab.notifications.service.NotificationService;
import java.time.LocalDateTime;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class LoanAlertListenerTest {

    @Mock
    private NotificationService service;
    @InjectMocks
    private LoanAlertListener listener;

    private static final LoanStatusChangedEvent EVENT = new LoanStatusChangedEvent(7L, 3L, "APROBADO", "RECHAZADO",
            "NO_RECOGIDO", null, LocalDateTime.of(2031, 6, 10, 10, 0), null);

    @Test
    void delegatesTheEventToTheService() {
        listener.onLoanStatusChanged(EVENT);

        verify(service).createForLoanEvent(EVENT);
    }

    @Test
    void aServiceFailurePropagatesSoTheTransitionRollsBack() {
        when(service.createForLoanEvent(EVENT)).thenThrow(new IllegalStateException("fallo"));

        assertThatThrownBy(() -> listener.onLoanStatusChanged(EVENT)).isInstanceOf(IllegalStateException.class);
    }
}
