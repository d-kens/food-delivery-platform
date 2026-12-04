package com.example.notification_service.novu;

public class NovuRejectedException extends NovuRequestException {

    public NovuRejectedException(String message) {
        super(message);
    }
}
