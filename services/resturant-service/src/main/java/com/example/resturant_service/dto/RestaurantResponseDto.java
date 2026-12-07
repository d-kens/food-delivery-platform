package com.example.resturant_service.dto;

import java.time.Instant;

public record RestaurantResponseDto(
        String id,
        String name,
        String description,
        String logoUrl,
        String coverImageUrl,
        String email,
        String phoneNumber,
        String status,
        Instant createdAt,
        Instant updatedAt
) {
}
