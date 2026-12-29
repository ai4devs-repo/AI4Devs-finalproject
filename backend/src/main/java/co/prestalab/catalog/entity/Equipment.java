package co.prestalab.catalog.entity;

import co.prestalab.catalog.domain.EquipmentStatus;
import co.prestalab.shared.entity.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.util.Objects;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.SQLDelete;

/**
 * Tipo de equipo del catalogo con su numero de unidades (tabla {@code equipment}, migracion V3; HU-02a, HU-02b,
 * HU-03, HU-05d).
 *
 * <p>Invariantes que repiten los {@code CHECK} y las reglas de forma para fallar antes de llegar a MySQL: codigo y
 * nombre sin espacios en los extremos y no vacios; descripcion vacia guardada como NULL; al crear o editar, unidades
 * totales de al menos 1 (RN-02a.3); solo la devolucion con DANADO o PERDIDO puede dejarlas en 0 (RN-05d.3). Que el
 * codigo sea unico (RN-02a.2) lo garantiza {@code uk_equipment_inventory_code}, incluidas las bajas, y que el total no
 * baje de lo comprometido (RN-02a.6) lo valida el servicio con los datos de {@code loans}.
 *
 * <p>Borrado logico sin {@code @SQLRestriction} (ADR 0001, R-7): los prestamos de un equipo dado de baja lo siguen
 * referenciando por id (D-3) para el historial, el CSV y las alertas. Los repositorios filtran {@code deleted_at} de
 * forma explicita. La baja es {@link #softDelete(java.time.Clock)} con el reloj de la aplicacion; {@code @SQLDelete}
 * es solo una red de seguridad contra el borrado fisico y respeta el bloqueo optimista (Hibernate enlaza el id y la
 * version de una entidad versionada).
 *
 * <p>La categoria es una relacion unidireccional LAZY dentro del modulo. Para listar equipos con el nombre de su
 * categoria se usa {@code @EntityGraph} (ver {@code EquipmentRepository}) y nunca la carga perezosa fila a fila (N+1).
 * {@link #getCategoryId()} se lee de una columna de solo lectura, asi que no inicializa el proxy.
 */
@Entity
@Table(name = "equipment")
@SQLDelete(sql = "UPDATE equipment SET deleted_at = CURRENT_TIMESTAMP, version = version + 1 "
        + "WHERE id = ? AND version = ? AND deleted_at IS NULL")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Equipment extends BaseEntity {

    public static final int INVENTORY_CODE_MAX_LENGTH = 30;
    public static final int NAME_MAX_LENGTH = 120;
    public static final int DESCRIPTION_MAX_LENGTH = 500;
    /** Minimo de unidades al crear o editar manualmente (RN-02a.3). */
    public static final int MIN_UNITS = 1;

    @Column(name = "inventory_code", nullable = false, length = INVENTORY_CODE_MAX_LENGTH, unique = true)
    private String inventoryCode;

    @Column(name = "name", nullable = false, length = NAME_MAX_LENGTH)
    private String name;

    @Column(name = "description", length = DESCRIPTION_MAX_LENGTH)
    private String description;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "category_id", nullable = false)
    private Category category;

    /** Misma columna que {@link #category}, de solo lectura: da el id sin inicializar el proxy de la categoria. */
    @Column(name = "category_id", insertable = false, updatable = false)
    private Long categoryId;

    @Column(name = "total_units", nullable = false)
    private int totalUnits;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private EquipmentStatus status;

    /** Bloqueo optimista de las ediciones desde la interfaz (el cliente envia la version que leyo). */
    @Version
    @Column(name = "version", nullable = false)
    private long version;

    private Equipment(String inventoryCode, String name, String description, Category category, int totalUnits,
            EquipmentStatus status) {
        apply(inventoryCode, name, description, category, totalUnits, status);
    }

    /** Alta de un equipo (HU-02a). Las unidades deben ser al menos 1 (RN-02a.3). */
    public static Equipment create(String inventoryCode, String name, String description, Category category,
            int totalUnits, EquipmentStatus status) {
        return new Equipment(inventoryCode, name, description, category, totalUnits, status);
    }

    /**
     * Edicion manual (HU-02a). Las unidades deben ser al menos 1; que no bajen de las comprometidas (RN-02a.6) lo
     * comprueba el servicio antes de llamar, con la fila bloqueada.
     */
    public void update(String inventoryCode, String name, String description, Category category, int totalUnits,
            EquipmentStatus status) {
        requireActive();
        apply(inventoryCode, name, description, category, totalUnits, status);
    }

    /**
     * Reduccion automatica por una devolucion con unidades DANADO o PERDIDO (HU-05d, RN-05d.2). Es la unica operacion
     * que puede dejar el total en 0 (RN-05d.3) y no aplica la regla de comprometidas (RN-02a.6). Tambien procede
     * sobre un equipo dado de baja, porque sus prestamos activos se siguen devolviendo.
     */
    public void decreaseTotalUnits(int units) {
        if (units < 1) {
            throw new IllegalArgumentException("units debe ser al menos 1");
        }
        if (units > totalUnits) {
            throw new IllegalArgumentException("units no puede superar las unidades totales");
        }
        totalUnits -= units;
    }

    public boolean isActive() {
        return !isDeleted();
    }

    /** Se puede incluir en una nueva solicitud: activo y DISPONIBLE (RN-02a.4, RN-02b.4). */
    public boolean isRequestable() {
        return isActive() && status == EquipmentStatus.DISPONIBLE;
    }

    private void apply(String inventoryCode, String name, String description, Category category, int totalUnits,
            EquipmentStatus status) {
        Objects.requireNonNull(category, "category");
        if (category.isDeleted()) {
            throw new IllegalArgumentException("category esta dada de baja");
        }
        if (totalUnits < MIN_UNITS) {
            throw new IllegalArgumentException("totalUnits debe ser al menos " + MIN_UNITS);
        }
        this.inventoryCode = requireText(inventoryCode, "inventoryCode", INVENTORY_CODE_MAX_LENGTH);
        this.name = requireText(name, "name", NAME_MAX_LENGTH);
        this.description = optionalText(description, "description", DESCRIPTION_MAX_LENGTH);
        this.category = category;
        this.categoryId = category.getId();
        this.totalUnits = totalUnits;
        this.status = Objects.requireNonNull(status, "status");
    }

    private void requireActive() {
        if (isDeleted()) {
            throw new IllegalStateException("El equipo esta dado de baja");
        }
    }

    private static String requireText(String value, String field, int maxLength) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " es obligatorio");
        }
        return checkLength(value.strip(), field, maxLength);
    }

    private static String optionalText(String value, String field, int maxLength) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return checkLength(value.strip(), field, maxLength);
    }

    private static String checkLength(String value, String field, int maxLength) {
        // VARCHAR(n) cuenta caracteres (puntos de codigo), no unidades UTF-16.
        if (value.codePointCount(0, value.length()) > maxLength) {
            throw new IllegalArgumentException(field + " supera " + maxLength + " caracteres");
        }
        return value;
    }
}
