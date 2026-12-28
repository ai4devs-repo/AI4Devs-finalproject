package co.prestalab.shared.mapper;

import org.mapstruct.MapperConfig;
import org.mapstruct.ReportingPolicy;

/** Configuracion comun de MapStruct: {@code @Mapper(config = SharedMapperConfig.class)}. Campo sin mapear = error. */
@MapperConfig(componentModel = "spring", unmappedTargetPolicy = ReportingPolicy.ERROR, uses = TimeMapper.class)
public interface SharedMapperConfig {}
