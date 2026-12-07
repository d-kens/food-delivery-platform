package com.example.resturant_service.service;

import com.example.resturant_service.repository.RestaurantRepository;
import com.example.resturant_service.service.mapper.RestaurantMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class RestaurantService {

    private final RestaurantMapper restaurantMapper;
    private final RestaurantRepository restaurantRepository;

}
