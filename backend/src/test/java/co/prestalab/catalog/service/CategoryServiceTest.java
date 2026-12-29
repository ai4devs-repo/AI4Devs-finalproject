package co.prestalab.catalog.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import co.prestalab.catalog.api.CategoryView;
import co.prestalab.catalog.entity.Category;
import co.prestalab.catalog.mapper.CategoryMapperImpl;
import co.prestalab.catalog.repository.CategoryRepository;
import co.prestalab.shared.config.CacheNames;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(MockitoExtension.class)
class CategoryServiceTest {

    @Mock
    private CategoryRepository categories;

    private static Category category(long id, String name) {
        Category category = org.springframework.beans.BeanUtils.instantiateClass(Category.class);
        ReflectionTestUtils.setField(category, "id", id);
        ReflectionTestUtils.setField(category, "name", name);
        return category;
    }

    @Test
    void returnsTheActiveCategoriesAsViewsInRepositoryOrder() {
        when(categories.findAllByDeletedAtIsNullOrderByNameAsc())
                .thenReturn(List.of(category(1, "Audiovisual"), category(2, "Cómputo")));

        List<CategoryView> views = new CategoryService(categories, new CategoryMapperImpl()).findAll();

        assertThat(views).containsExactly(new CategoryView(1L, "Audiovisual"), new CategoryView(2L, "Cómputo"));
        verify(categories).findAllByDeletedAtIsNullOrderByNameAsc();
    }

    @Test
    void returnsAnEmptyListWhenThereAreNoCategories() {
        when(categories.findAllByDeletedAtIsNullOrderByNameAsc()).thenReturn(List.of());

        assertThat(new CategoryService(categories, new CategoryMapperImpl()).findAll()).isEmpty();
    }

    @Test
    void theListIsCachedInTheCategoriesCacheWithAConstantKey() throws NoSuchMethodException {
        Cacheable cacheable = CategoryService.class.getMethod("findAll").getAnnotation(Cacheable.class);

        assertThat(cacheable).isNotNull();
        assertThat(cacheable.cacheNames()).containsExactly(CacheNames.CATEGORIES);
        assertThat(cacheable.key()).isEqualTo("'all'");
    }
}
