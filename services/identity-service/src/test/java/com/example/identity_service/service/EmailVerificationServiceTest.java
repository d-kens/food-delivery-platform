package com.example.identity_service.service;

import com.example.identity_service.common.AccountActionPurpose;
import com.example.identity_service.common.UserStatus;
import com.example.identity_service.config.AccountActionProperties;
import com.example.identity_service.entity.AccountActionToken;
import com.example.identity_service.entity.User;
import com.example.identity_service.event.NotificationEvent;
import com.example.identity_service.exception.InvalidAccountActionTokenException;
import com.example.identity_service.outbox.OutboxService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class EmailVerificationServiceTest {

    private static final UUID USER_ID = UUID.randomUUID();

    private final AccountActionTokenService accountActionTokenService = mock(AccountActionTokenService.class);
    private final OutboxService outboxService = mock(OutboxService.class);

    private final EmailVerificationService service = new EmailVerificationService(accountActionTokenService,
            new AccountActionProperties(Duration.ofMinutes(30), Duration.ofHours(24), Duration.ofMinutes(1),
                    "http://localhost:4200/account/delete/confirm", "http://localhost:4200/account/email/confirm",
                    "http://localhost:4200/verify-email"),
            outboxService);

    private User user;

    @BeforeEach
    void setUp() {
        user = User.builder().id(USER_ID).email("jane.doe@gmail.com").firstName("Jane").lastName("Doe")
                .status(UserStatus.ACTIVE).build();
    }

    @Test
    void sendVerification_createsTokenForCurrentEmailAndSendsLink() {
        when(accountActionTokenService.create(user, AccountActionPurpose.VERIFY_EMAIL, "jane.doe@gmail.com"))
                .thenReturn(Optional.of("raw-token"));

        service.sendVerification(user);

        var captor = ArgumentCaptor.forClass(NotificationEvent.class);
        verify(outboxService).saveNotification(captor.capture());
        var notification = captor.getValue();
        assertThat(notification.type()).isEqualTo(NotificationEvent.VERIFY_EMAIL);
        assertThat(notification.recipientId()).isEqualTo(USER_ID);
        assertThat(notification.email()).isEqualTo("jane.doe@gmail.com");
        assertThat(notification.payload())
                .containsEntry("firstName", "Jane")
                .containsEntry("verifyUrl", "http://localhost:4200/verify-email?token=raw-token")
                .containsEntry("expiresInHours", 24L);
    }

    @Test
    void sendVerification_sendsNothing_whenALinkWasJustSent() {
        when(accountActionTokenService.create(any(), any(), any())).thenReturn(Optional.empty());

        service.sendVerification(user);

        verify(outboxService, never()).saveNotification(any());
    }

    @Test
    void sendVerification_doesNothing_whenAlreadyVerified() {
        user.setEmailVerifiedAt(Instant.now());

        service.sendVerification(user);

        verifyNoInteractions(accountActionTokenService, outboxService);
    }

    @Test
    void verify_marksEmailVerified() {
        when(accountActionTokenService.consume("raw-token", AccountActionPurpose.VERIFY_EMAIL))
                .thenReturn(token("jane.doe@gmail.com"));

        service.verify("raw-token");

        assertThat(user.getEmailVerifiedAt()).isNotNull();
    }

    @Test
    void verify_keepsOriginalTime_whenAlreadyVerified() {
        var verifiedAt = Instant.parse("2026-01-01T00:00:00Z");
        user.setEmailVerifiedAt(verifiedAt);
        when(accountActionTokenService.consume("raw-token", AccountActionPurpose.VERIFY_EMAIL))
                .thenReturn(token("jane.doe@gmail.com"));

        service.verify("raw-token");

        assertThat(user.getEmailVerifiedAt()).isEqualTo(verifiedAt);
    }

    @Test
    void verify_throws_whenEmailChangedSinceLinkWasSent() {
        when(accountActionTokenService.consume("raw-token", AccountActionPurpose.VERIFY_EMAIL))
                .thenReturn(token("old@gmail.com"));

        assertThatThrownBy(() -> service.verify("raw-token"))
                .isInstanceOf(InvalidAccountActionTokenException.class);

        assertThat(user.isEmailVerified()).isFalse();
    }

    @Test
    void verify_throws_whenTokenInvalid() {
        when(accountActionTokenService.consume("bad-token", AccountActionPurpose.VERIFY_EMAIL))
                .thenThrow(new InvalidAccountActionTokenException());

        assertThatThrownBy(() -> service.verify("bad-token"))
                .isInstanceOf(InvalidAccountActionTokenException.class);
    }

    private AccountActionToken token(String email) {
        return AccountActionToken.builder()
                .user(user)
                .purpose(AccountActionPurpose.VERIFY_EMAIL)
                .tokenHash("hashed-token")
                .newEmail(email)
                .expiresAt(Instant.now().plusSeconds(600))
                .build();
    }
}
