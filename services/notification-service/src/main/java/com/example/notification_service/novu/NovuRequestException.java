package com.example.notification_service.novu;

public class NovuRequestException extends RuntimeException {

    public NovuRequestException(String message) {
        super(message);
    }

    static NovuRequestException of(String operation, int status, String reason) {
        var message = "Novu %s failed with status %d: %s".formatted(operation, status, reason);
        return isRetryable(status) ? new NovuRequestException(message) : new NovuRejectedException(message);
    }

    private static boolean isRetryable(int status) {
        return status == 408 || status == 429 || status >= 500;
    }
}
