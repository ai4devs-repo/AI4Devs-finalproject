package co.prestalab.catalog.repository;

import co.prestalab.catalog.entity.Category;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Categorias del catalogo (solo lectura para la aplicacion: se cargan por migracion, S-3). Sin {@code @SQLRestriction}
 * en {@link Category}: cada consulta indica si excluye las dadas de baja. Prohibido invocar {@code delete*}
 * (ArchitectureTest).
 */
public interface CategoryRepository extends JpaRepository<Category, Long> {

    /** {@code GET /api/categories}: activas ordenadas por nombre ({@code uk_categories_name}). Cacheable en el servicio. */
    List<Category> findAllByDeletedAtIsNullOrderByNameAsc();

    /** Alta y edicion de equipos: la {@code categoryId} recibida existe y esta activa (si no, 400 en ese campo). */
    Optional<Category> findByIdAndDeletedAtIsNull(Long id);
}
