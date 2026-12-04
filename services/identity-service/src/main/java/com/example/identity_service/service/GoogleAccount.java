package com.example.identity_service.service;

public record GoogleAccount(
        String subject,
        String email,
        boolean emailVerified,
        String firstName,
        String lastName
) {
}
