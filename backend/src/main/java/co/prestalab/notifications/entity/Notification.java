package co.prestalab.notifications.entity;

import co.prestalab.notifications.domain.NotificationType;
import co.prestalab.shared.entity.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.SQLDelete;

/**
 * Alerta dentro de la aplicacion para un destinatario y un prestamo (tabla {@code notifications}, migracion V6). El
 * destinatario y el prestamo se referencian solo por id (ADR D-3). Las filas se insertan con una consulta nativa
 * idempotente ({@code NotificationRepository#insertIfAbsent}); esta entidad sirve para leer y marcar como leida.
 */
@Entity
@Table(name = "notifications")
@SQLDelete(sql = "UPDATE notifications SET deleted_at = CURRENT_TIMESTAMP WHERE id = ? AND deleted_at IS NULL")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Notification extends BaseEntity {

    @Column(name = "recipient_id", nullable = false, updatable = false)
    private Long recipientId;

    @Column(name = "loan_id", nullable = false, updatable = false)
    private Long loanId;

    @Enumerated(EnumType.STRING)
    @Column(name = "notification_type", nullable = false, updatable = false)
    private NotificationType type;

    @Column(name = "read_at")
    private LocalDateTime readAt;

    @Column(name = "closed_at")
    private LocalDateTime closedAt;

    /** Marca como leida con la hora del reloj. Idempotente: conserva el primer {@code readAt}. */
    public void markRead(Clock clock) {
        if (readAt == null) {
            readAt = LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS);
        }
    }
}
