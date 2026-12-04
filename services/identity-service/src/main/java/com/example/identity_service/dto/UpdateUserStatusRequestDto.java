package com.example.identity_service.dto;

import com.example.identity_service.common.UserStatus;
import jakarta.validation.constraints.NotNull;

public record UpdateUserStatusRequestDto(
        @NotNull(message = "Status is required")
        UserStatus status
) {
}
