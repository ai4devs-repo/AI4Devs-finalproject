package co.prestalab.notifications.event;

import co.prestalab.loans.api.event.LoanStatusChangedEvent;
import co.prestalab.notifications.service.NotificationService;
import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * Atiende {@link LoanStatusChangedEvent} de forma sincrona, dentro de la transaccion de la transicion (ADR D-5): si la
 * alerta falla, la transicion se revierte y la tarea la reintenta en su siguiente ejecucion.
 */
@Component
@RequiredArgsConstructor
public class LoanAlertListener {

    private final NotificationService notificationService;

    @EventListener
    public void onLoanStatusChanged(LoanStatusChangedEvent event) {
        notificationService.createForLoanEvent(event);
    }
}
