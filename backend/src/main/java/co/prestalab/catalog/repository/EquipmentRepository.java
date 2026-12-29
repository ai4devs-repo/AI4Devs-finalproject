package co.prestalab.catalog.repository;

import co.prestalab.catalog.domain.EquipmentStatus;
import co.prestalab.catalog.entity.Equipment;
import jakarta.persistence.LockModeType;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * Equipos del catalogo. Sin {@code @SQLRestriction} en {@link Equipment} (ADR 0001, R-7): cada consulta indica si
 * incluye los equipos dados de baja. Prohibido invocar {@code delete*} (ArchitectureTest): la baja es
 * {@code Equipment#softDelete(Clock)}.
 *
 * <p>N+1: las lecturas que devuelven equipos para mapearlos con el nombre de su categoria usan
 * {@code @EntityGraph(attributePaths = "category")} (un solo SELECT con la union a {@code categories} por llave
 * primaria). Las consultas con bloqueo no la usan, porque {@code FOR UPDATE} sobre una union bloquearia tambien la fila
 * de la categoria.
 */
public interface EquipmentRepository extends JpaRepository<Equipment, Long> {

    /** Caracter de escape de {@link #searchActive} (evita la barra invertida, que MySQL trata como escape en literales). */
    char LIKE_ESCAPE = '!';

    /**
     * Patron "contiene" para {@link #searchActive}: escapa los comodines del texto del usuario ({@code %}, {@code _}
     * y el propio escape) para que se busquen literalmente. NULL o en blanco devuelve NULL (sin filtro de nombre).
     */
    static String containsPattern(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        StringBuilder pattern = new StringBuilder("%");
        for (char ch : text.strip().toCharArray()) {
            if (ch == LIKE_ESCAPE || ch == '%' || ch == '_') {
                pattern.append(LIKE_ESCAPE);
            }
            pattern.append(ch);
        }
        return pattern.append('%').toString();
    }

    /** Detalle de un equipo activo con su categoria en la misma consulta ({@code GET /api/equipment/{id}}). */
    @EntityGraph(attributePaths = "category")
    Optional<Equipment> findWithCategoryByIdAndDeletedAtIsNull(Long id);

    /** Alta (RN-02a.2): el codigo queda tomado tambien por equipos dados de baja, como {@code uk_equipment_inventory_code}. */
    boolean existsByInventoryCode(String inventoryCode);

    /** Edicion (RN-02a.2): otro equipo, activo o dado de baja, ya usa el codigo. */
    boolean existsByInventoryCodeAndIdNot(String inventoryCode, Long id);

    /**
     * Edicion y baja: bloquea la fila del equipo activo ({@code SELECT ... FOR UPDATE} por llave primaria) para
     * comprobar las unidades comprometidas o los prestamos activos sin que una aprobacion se cuele en medio. Respeta el
     * orden de bloqueo users, loans, equipment (ADR 2.4): quien llame ya debe haber bloqueado los prestamos si hace
     * falta. No une {@code categories}, asi que solo bloquea esta fila.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select e from Equipment e where e.id = :id and e.deletedAt is null")
    Optional<Equipment> findActiveByIdForUpdate(@Param("id") Long id);

    /**
     * Bloquea con {@code FOR SHARE} los equipos activos de la lista, por {@code id} ascendente (el orden fijo evita
     * interbloqueos). Lo usa la creacion de solicitudes para no cruzarse con una baja o edicion simultanea. Sin union
     * a categorias: solo bloquea filas de {@code equipment}.
     */
    @Lock(LockModeType.PESSIMISTIC_READ)
    @Query("select e from Equipment e where e.id in :ids and e.deletedAt is null order by e.id")
    List<Equipment> findActiveByIdInForShare(@Param("ids") Collection<Long> ids);

    /** Igual que {@link #findActiveByIdInForShare} con {@code FOR UPDATE}: serializa aprobaciones y entregas. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select e from Equipment e where e.id in :ids and e.deletedAt is null order by e.id")
    List<Equipment> findActiveByIdInForUpdate(@Param("ids") Collection<Long> ids);

    /**
     * {@code FOR UPDATE} por {@code id} ascendente, incluidos los equipos dados de baja o en MANTENIMIENTO: la
     * devolucion con unidades DANADO o PERDIDO resta del total aunque el equipo ya no se pueda solicitar (RN-05d.2).
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select e from Equipment e where e.id in :ids order by e.id")
    List<Equipment> findAllByIdInForUpdateIncludingRetired(@Param("ids") Collection<Long> ids);

    /** Equipos por codigo de inventario, incluidos los dados de baja (siembra de demostracion). */
    List<Equipment> findAllByInventoryCodeIn(Collection<String> inventoryCodes);

    /** Lectura de presentacion por lote, incluidos los equipos dados de baja (los prestamos los siguen mostrando). */
    @Query("select e from Equipment e where e.id in :ids")
    List<Equipment> findAllByIdIncludingRetired(@Param("ids") Collection<Long> ids);

    /**
     * Busqueda paginada de equipos activos para el catalogo con disponibilidad (HU-03, {@code GET /api/equipment}) y el
     * inventario (HU-02a, {@code GET /api/equipment/inventory}). Los filtros nulos no se aplican.
     *
     * <ul>
     *   <li>{@code namePattern}: coincidencia parcial sobre el nombre (RN-03.1), construida con
     *       {@link #containsPattern(String)}. La colacion {@code utf8mb4_0900_ai_ci} la hace insensible a mayusculas y
     *       tildes ("camara" encuentra "Cámara"), sin {@code lower()}.</li>
     *   <li>{@code categoryId}: categoria exacta (RN-03.1); se compara la columna, sin unir {@code categories}.</li>
     *   <li>{@code status}: solo el inventario lo usa; el catalogo muestra MANTENIMIENTO como "No disponible"
     *       (RN-03.4) y pasa NULL.</li>
     * </ul>
     *
     * <p>Indices: {@code idx_equipment_deleted_at_name} sin categoria e {@code idx_equipment_category_deleted_at_name}
     * con ella; ambos devuelven las filas ordenadas por nombre, asi que {@code Sort.by("name").and(Sort.by("id"))} no
     * ordena en memoria (el {@code id} desempata nombres repetidos y estabiliza la paginacion). La disponibilidad de la
     * pagina se pide despues a {@code EquipmentUsageService.retainedUnits(ids, from, to)} en una sola consulta: nunca
     * por equipo.
     */
    @EntityGraph(attributePaths = "category")
    @Query(value = """
            select e from Equipment e
            where e.deletedAt is null
              and (:categoryId is null or e.categoryId = :categoryId)
              and (:status is null or e.status = :status)
              and (:namePattern is null or e.name like :namePattern escape '!')
            """,
            countQuery = """
            select count(e) from Equipment e
            where e.deletedAt is null
              and (:categoryId is null or e.categoryId = :categoryId)
              and (:status is null or e.status = :status)
              and (:namePattern is null or e.name like :namePattern escape '!')
            """)
    Page<Equipment> searchActive(@Param("namePattern") String namePattern, @Param("categoryId") Long categoryId,
            @Param("status") EquipmentStatus status, Pageable pageable);
}
