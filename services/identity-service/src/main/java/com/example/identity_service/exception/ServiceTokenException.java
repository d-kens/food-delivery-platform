package com.example.identity_service.exception;

import lombok.Getter;
import org.springframework.http.HttpStatus;

@Getter
public class ServiceTokenException extends RuntimeException {

    private final HttpStatus status;
    private final String error;

    private ServiceTokenException(HttpStatus status, String error, String description) {
        super(description);
        this.status = status;
        this.error = error;
    }

    public static ServiceTokenException invalidClient() {
        return new ServiceTokenException(HttpStatus.UNAUTHORIZED, "invalid_client", "Client authentication failed");
    }

    public static ServiceTokenException invalidRequest(String description) {
        return new ServiceTokenException(HttpStatus.BAD_REQUEST, "invalid_request", description);
    }

    public static ServiceTokenException unsupportedGrantType() {
        return new ServiceTokenException(HttpStatus.BAD_REQUEST, "unsupported_grant_type", "Only client_credentials is supported");
    }

    public static ServiceTokenException invalidScope() {
        return new ServiceTokenException(HttpStatus.BAD_REQUEST, "invalid_scope", "The requested scope is not allowed for this client");
    }
}
