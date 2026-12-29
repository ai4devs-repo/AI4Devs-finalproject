package co.prestalab.catalog.service;

import co.prestalab.catalog.api.CategoryView;
import co.prestalab.catalog.mapper.CategoryMapper;
import co.prestalab.catalog.repository.CategoryRepository;
import co.prestalab.shared.config.CacheNames;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Lectura de categorias. Solo se cargan por semillas (S-3): no hay escritura que invalidar hoy; si alguna vez la hay,
 * debe llevar {@code @CacheEvict(cacheNames = CacheNames.CATEGORIES, allEntries = true)} (ADR 0001, 4.1).
 */
@Service
@RequiredArgsConstructor
public class CategoryService {

    private final CategoryRepository categories;
    private final CategoryMapper mapper;

    /** Categorias activas por nombre. Se cachea el registro inmutable {@link CategoryView}, nunca la entidad. */
    @Cacheable(cacheNames = CacheNames.CATEGORIES, key = "'all'")
    @Transactional(readOnly = true)
    public List<CategoryView> findAll() {
        return categories.findAllByDeletedAtIsNullOrderByNameAsc().stream().map(mapper::toView).toList();
    }
}
