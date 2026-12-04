package com.example.identity_service.config;

import com.example.identity_service.common.AccountActionPurpose;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

@ConfigurationProperties(prefix = "security.account-action")
public record AccountActionProperties(
        Duration ttl,
        Duration emailVerificationTtl,
        Duration requestInterval,
        String deleteConfirmUrl,
        String emailConfirmUrl,
        String verifyEmailUrl
) {

    public Duration ttlFor(final AccountActionPurpose purpose) {
        return purpose == AccountActionPurpose.VERIFY_EMAIL ? emailVerificationTtl : ttl;
    }
}
