package com.example.resturant_service.service.mapper;


import com.example.resturant_service.dto.CreateRestaurantRequestDto;
import com.example.resturant_service.entity.Restaurant;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

@Mapper(componentModel = "spring")
public interface RestaurantMapper {

    @Mapping(target = "id", ignore = true)
    @Mapping(target = "status", ignore = true)
    @Mapping(target = "createdAt", ignore = true)
    @Mapping(target = "updatedAt", ignore = true)
    Restaurant toRestaurantEntity(CreateRestaurantRequestDto request);
}
