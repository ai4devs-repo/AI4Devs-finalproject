package co.prestalab.catalog.mapper;

import co.prestalab.catalog.dto.EquipmentAvailabilityResponse;
import co.prestalab.catalog.dto.EquipmentResponse;
import co.prestalab.catalog.entity.Equipment;
import co.prestalab.shared.mapper.SharedMapperConfig;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

@Mapper(config = SharedMapperConfig.class)
public interface EquipmentMapper {

    /** {@code committedUnits} viene de {@code loans} y no es una columna del equipo. */
    @Mapping(target = "id", source = "equipment.id")
    @Mapping(target = "inventoryCode", source = "equipment.inventoryCode")
    @Mapping(target = "name", source = "equipment.name")
    @Mapping(target = "description", source = "equipment.description")
    @Mapping(target = "categoryId", source = "equipment.categoryId")
    @Mapping(target = "categoryName", source = "equipment.category.name")
    @Mapping(target = "totalUnits", source = "equipment.totalUnits")
    @Mapping(target = "committedUnits", source = "committedUnits")
    @Mapping(target = "status", source = "equipment.status")
    @Mapping(target = "version", source = "equipment.version")
    @Mapping(target = "createdAt", source = "equipment.createdAt")
    EquipmentResponse toResponse(Equipment equipment, int committedUnits);

    /** Vista del catalogo: las unidades disponibles las calcula el servicio con las retenidas de {@code loans}. */
    @Mapping(target = "id", source = "equipment.id")
    @Mapping(target = "inventoryCode", source = "equipment.inventoryCode")
    @Mapping(target = "name", source = "equipment.name")
    @Mapping(target = "description", source = "equipment.description")
    @Mapping(target = "categoryId", source = "equipment.categoryId")
    @Mapping(target = "categoryName", source = "equipment.category.name")
    @Mapping(target = "totalUnits", source = "equipment.totalUnits")
    @Mapping(target = "status", source = "equipment.status")
    @Mapping(target = "availableUnits", source = "availableUnits")
    EquipmentAvailabilityResponse toAvailability(Equipment equipment, int availableUnits);
}
