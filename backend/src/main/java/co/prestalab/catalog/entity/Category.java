package co.prestalab.catalog.entity;

import co.prestalab.shared.entity.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.SQLDelete;

/**
 * Categoria del catalogo (tabla {@code categories}, migracion V3). Solo se cargan por migracion (S-3, A-5 del ADR
 * 0001): no hay endpoint de gestion ni factoria publica, asi que la entidad es de solo lectura para la aplicacion.
 *
 * <p>Borrado logico sin {@code @SQLRestriction} (ADR 0001, R-7): {@code equipment.category_id} la referencia aunque
 * llegara a darse de baja, y un filtro global haria fallar la carga de esos equipos. Los repositorios filtran
 * {@code deleted_at} de forma explicita. {@code @SQLDelete} es solo una red de seguridad contra el borrado fisico.
 */
@Entity
@Table(name = "categories")
@SQLDelete(sql = "UPDATE categories SET deleted_at = CURRENT_TIMESTAMP WHERE id = ? AND deleted_at IS NULL")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Category extends BaseEntity {

    public static final int NAME_MAX_LENGTH = 80;
    public static final int DESCRIPTION_MAX_LENGTH = 255;

    @Column(name = "name", nullable = false, length = NAME_MAX_LENGTH, unique = true, updatable = false)
    private String name;

    @Column(name = "description", length = DESCRIPTION_MAX_LENGTH, updatable = false)
    private String description;

    public boolean isActive() {
        return !isDeleted();
    }
}
