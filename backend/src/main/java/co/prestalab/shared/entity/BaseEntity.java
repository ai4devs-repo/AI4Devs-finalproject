package co.prestalab.shared.entity;

import jakarta.persistence.Column;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.MappedSuperclass;
import java.time.Clock;
import java.time.LocalDateTime;
import lombok.Getter;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

/**
 * Base de las entidades (ADR 0001, Anexo C): id, auditoria con el {@code Clock} de la aplicacion (nunca el de MySQL)
 * y borrado logico. No hay {@code @SQLRestriction}: los repositorios filtran {@code deletedAt} de forma explicita.
 * Prohibido el borrado fisico: la baja es {@link #softDelete(Clock)}.
 */
@MappedSuperclass
@EntityListeners(AuditingEntityListener.class)
@Getter
public abstract class BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @CreatedDate
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @LastModifiedDate
    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    @Column(name = "deleted_at")
    private LocalDateTime deletedAt;

    public boolean isDeleted() {
        return deletedAt != null;
    }

    /** Marca la baja logica con la hora del reloj de la aplicacion. Idempotente: conserva la primera fecha. */
    public void softDelete(Clock clock) {
        if (deletedAt == null) {
            deletedAt = LocalDateTime.now(clock);
        }
    }
}
