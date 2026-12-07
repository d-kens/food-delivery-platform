package com.example.resturant_service.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record CreateRestaurantRequestDto(
        @NotBlank(message = "Restaurant name is required")
        @Size(max = 150, message = "Restaurant name must be at most 150 characters")
        String name,

        String description,

        String logoUrl,

        String coverImageUrl,

        @Email(message = "Email must be a valid email")
        @Size(max = 255, message = "Email must be at most 255 characters")
        String email,

        @Size(max = 20, message = "Phone number must be at most 20 characters")
        String phoneNumber
) {
}
