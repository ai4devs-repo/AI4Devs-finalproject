package co.prestalab.shared.mapper;

import org.mapstruct.InjectionStrategy;
import org.mapstruct.MapperConfig;
import org.mapstruct.ReportingPolicy;

/** Configuracion comun de MapStruct: {@code @Mapper(config = SharedMapperConfig.class)}. Campo sin mapear = error. Los mappers
 * reciben sus dependencias por constructor (sin {@code @Autowired} en campos). */
@MapperConfig(componentModel = "spring", unmappedTargetPolicy = ReportingPolicy.ERROR, uses = TimeMapper.class,
        injectionStrategy = InjectionStrategy.CONSTRUCTOR)
public interface SharedMapperConfig {}
