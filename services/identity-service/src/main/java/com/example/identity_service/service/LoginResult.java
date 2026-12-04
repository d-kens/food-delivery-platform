package com.example.identity_service.service;

import com.example.identity_service.dto.UserResponseDto;

public record LoginResult(
        UserResponseDto user,
        String accessToken,
        String refreshToken
) {
}
