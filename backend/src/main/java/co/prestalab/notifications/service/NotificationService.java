package co.prestalab.notifications.service;

import co.prestalab.auth.api.UserDirectoryService;
import co.prestalab.loans.api.LoanNotificationView;
import co.prestalab.loans.api.LoanQueryService;
import co.prestalab.loans.api.event.LoanStatusChangedEvent;
import co.prestalab.notifications.domain.AlertPolicy;
import co.prestalab.notifications.dto.NotificationResponse;
import co.prestalab.notifications.dto.UnreadCountResponse;
import co.prestalab.notifications.entity.Notification;
import co.prestalab.notifications.exception.NotificationNotFoundException;
import co.prestalab.notifications.mapper.NotificationMapper;
import co.prestalab.notifications.repository.NotificationRepository;
import co.prestalab.shared.dto.PageResponse;
import co.prestalab.shared.security.Role;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Alertas dentro de la aplicacion (PLAB-16, H-Alertas): crearlas a partir del cierre de un prestamo, listarlas,
 * contarlas y marcarlas como leidas. Cada persona solo ve las suyas.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class NotificationService {

    /** Tamano por defecto y maximo de la bandeja. */
    public static final int DEFAULT_PAGE_SIZE = 20;
    public static final int MAX_PAGE_SIZE = 50;

    private static final Sort NEWEST_FIRST = Sort.by(Sort.Direction.DESC, "createdAt").and(Sort.by(Sort.Direction.DESC, "id"));

    private final NotificationRepository notifications;
    private final UserDirectoryService users;
    private final LoanQueryService loanQueries;
    private final NotificationMapper mapper;
    private final Clock clock;

    /**
     * Crea las alertas que corresponden al cierre de un prestamo (RN-05e.3, RN-05a.11): NO_RECOGIDO avisa al titular y a
     * todos los ENCARGADO activos; SIN_RESOLVER_A_TIEMPO, al titular; cualquier otro evento no crea nada. Idempotente:
     * repetir el evento no duplica. Participa en la transaccion de la transicion; si falla, esta se revierte (D-5).
     *
     * @return numero de alertas nuevas
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public int createForLoanEvent(LoanStatusChangedEvent event) {
        var alert = AlertPolicy.forClosureReason(event.closureReason()).orElse(null);
        if (alert == null) {
            return 0;
        }
        Set<Long> recipients = new LinkedHashSet<>();
        recipients.add(event.studentId());
        if (alert.audience() == AlertPolicy.Audience.HOLDER_AND_STAFF) {
            recipients.addAll(users.findActiveIdsByRoles(List.of(Role.ENCARGADO)));
        }
        LocalDateTime createdAt = LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS);
        int created = 0;
        for (Long recipientId : recipients) {
            created += notifications.insertIfAbsent(recipientId, event.loanId(), alert.type().name(), createdAt);
        }
        log.info("Alertas {} del prestamo {}: {} nuevas para {} destinatarios", alert.type(), event.loanId(), created,
                recipients.size());
        return created;
    }

    /** Bandeja de la persona: abiertas, mas recientes primero, con los datos del prestamo leidos en bloque. */
    @Transactional(readOnly = true)
    public PageResponse<NotificationResponse> findMine(Long recipientId, boolean unreadOnly, int page, int size) {
        Pageable pageable = PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 1), MAX_PAGE_SIZE), NEWEST_FIRST);
        Page<Notification> result = unreadOnly
                ? notifications.findByRecipientIdAndClosedAtIsNullAndReadAtIsNullAndDeletedAtIsNull(recipientId, pageable)
                : notifications.findByRecipientIdAndClosedAtIsNullAndDeletedAtIsNull(recipientId, pageable);
        if (result.isEmpty()) {
            return PageResponse.from(result, notification -> null);
        }
        Map<Long, LoanNotificationView> loans = loanQueries
                .findNotificationViews(result.getContent().stream().map(Notification::getLoanId).toList());
        return PageResponse.from(result, notification -> mapper.toResponse(notification, loans.get(notification.getLoanId())));
    }

    /** Alertas sin leer de la persona. */
    @Transactional(readOnly = true)
    public UnreadCountResponse countUnread(Long recipientId) {
        return new UnreadCountResponse(
                notifications.countByRecipientIdAndClosedAtIsNullAndReadAtIsNullAndDeletedAtIsNull(recipientId));
    }

    /**
     * Marca como leida una alerta propia. Idempotente: conserva el primer {@code readAt}.
     *
     * @throws NotificationNotFoundException no existe o es de otra persona
     */
    @Transactional
    public void markRead(Long id, Long recipientId) {
        Notification notification = notifications.findByIdAndRecipientIdAndDeletedAtIsNull(id, recipientId)
                .orElseThrow(NotificationNotFoundException::new);
        if (notification.getReadAt() == null) {
            notification.markRead(clock);
            notifications.save(notification);
        }
    }
}
