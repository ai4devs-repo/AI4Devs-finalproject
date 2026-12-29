package co.prestalab.auth.mapper;

import co.prestalab.auth.dto.UserResponse;
import co.prestalab.auth.entity.User;
import co.prestalab.shared.mapper.SharedMapperConfig;
import org.mapstruct.Mapper;

@Mapper(config = SharedMapperConfig.class)
public interface UserMapper {

    UserResponse toResponse(User user);
}
