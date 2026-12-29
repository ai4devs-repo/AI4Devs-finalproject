package co.prestalab.catalog.mapper;

import co.prestalab.catalog.api.CategoryView;
import co.prestalab.catalog.dto.CategoryResponse;
import co.prestalab.catalog.entity.Category;
import co.prestalab.shared.mapper.SharedMapperConfig;
import org.mapstruct.Mapper;

@Mapper(config = SharedMapperConfig.class)
public interface CategoryMapper {

    CategoryView toView(Category category);

    CategoryResponse toResponse(CategoryView view);
}
