package com.example.identity_service.service;

import com.example.identity_service.common.AccountActionPurpose;
import com.example.identity_service.config.AccountActionProperties;
import com.example.identity_service.entity.User;
import com.example.identity_service.event.NotificationEvent;
import com.example.identity_service.exception.InvalidAccountActionTokenException;
import com.example.identity_service.outbox.OutboxService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.util.UriComponentsBuilder;

import java.time.Instant;

@Service
@RequiredArgsConstructor
public class EmailVerificationService {

    private final AccountActionTokenService accountActionTokenService;
    private final AccountActionProperties accountActionProperties;
    private final OutboxService outboxService;

    @Transactional
    public void sendVerification(final User user) {
        if (user.isEmailVerified()) {
            return;
        }

        accountActionTokenService.create(user, AccountActionPurpose.VERIFY_EMAIL, user.getEmail()).ifPresent(rawToken -> {
            var verifyUrl = UriComponentsBuilder.fromUriString(accountActionProperties.verifyEmailUrl())
                    .queryParam("token", rawToken)
                    .toUriString();
            outboxService.saveNotification(NotificationEvent.verifyEmail(
                    user, verifyUrl, accountActionProperties.emailVerificationTtl().toHours()));
        });
    }

    @Transactional
    public void verify(final String rawToken) {
        var token = accountActionTokenService.consume(rawToken, AccountActionPurpose.VERIFY_EMAIL);
        var user = token.getUser();

        if (!user.getEmail().equals(token.getNewEmail())) {
            throw new InvalidAccountActionTokenException();
        }

        if (!user.isEmailVerified()) {
            user.setEmailVerifiedAt(Instant.now());
        }
    }
}
