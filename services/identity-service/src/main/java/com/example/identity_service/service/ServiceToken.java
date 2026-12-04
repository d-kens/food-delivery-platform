package com.example.identity_service.service;

import java.time.Duration;
import java.util.Set;

public record ServiceToken(String value, Duration ttl, Set<String> scopes) {
}
