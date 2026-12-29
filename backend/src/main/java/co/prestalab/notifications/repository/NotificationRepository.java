package co.prestalab.notifications.repository;

import co.prestalab.notifications.entity.Notification;
import java.time.LocalDateTime;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * Alertas. Las consultas de la bandeja usan {@code idx_notifications_recipient_open}: abiertas ({@code closed_at} NULL)
 * y sin borrado logico. Prohibido invocar {@code delete*} (ArchitectureTest).
 */
public interface NotificationRepository extends JpaRepository<Notification, Long> {

    /**
     * Inserta la alerta si no existe ya para (destinatario, prestamo, tipo): repetir el evento no duplica. Se usa
     * {@code ON DUPLICATE KEY UPDATE id = id} y no {@code INSERT IGNORE}, que tambien ocultaria errores de llave
     * foranea. {@code created_at} llega del {@code Clock}. Devuelve 1 si inserto y 0 si ya existia.
     */
    @Modifying(flushAutomatically = true)
    @Query(value = """
            INSERT INTO notifications (recipient_id, loan_id, notification_type, created_at)
            VALUES (:recipientId, :loanId, :type, :createdAt)
            ON DUPLICATE KEY UPDATE id = id
            """, nativeQuery = true)
    int insertIfAbsent(@Param("recipientId") Long recipientId, @Param("loanId") Long loanId,
            @Param("type") String type, @Param("createdAt") LocalDateTime createdAt);

    /** Bandeja del destinatario: abiertas, mas recientes primero (el {@code Pageable} trae el orden). */
    Page<Notification> findByRecipientIdAndClosedAtIsNullAndDeletedAtIsNull(Long recipientId, Pageable pageable);

    /** Bandeja filtrada a las no leidas. */
    Page<Notification> findByRecipientIdAndClosedAtIsNullAndReadAtIsNullAndDeletedAtIsNull(Long recipientId,
            Pageable pageable);

    /** Contador de la campana. */
    long countByRecipientIdAndClosedAtIsNullAndReadAtIsNullAndDeletedAtIsNull(Long recipientId);

    /** Una alerta propia; una ajena no se devuelve. */
    Optional<Notification> findByIdAndRecipientIdAndDeletedAtIsNull(Long id, Long recipientId);
}
