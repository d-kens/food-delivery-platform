package com.example.identity_service.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

public record ServiceTokenResponseDto(
        @JsonProperty("access_token") String accessToken,
        @JsonProperty("token_type") String tokenType,
        @JsonProperty("expires_in") long expiresIn,
        @JsonProperty("scope") String scope
) {
}
