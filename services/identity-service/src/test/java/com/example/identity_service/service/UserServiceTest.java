package com.example.identity_service.service;

import com.example.identity_service.common.Role;
import com.example.identity_service.common.UserStatus;
import com.example.identity_service.dto.ChangePasswordRequestDto;
import com.example.identity_service.dto.UpdateUserRequestDto;
import com.example.identity_service.dto.UserResponseDto;
import com.example.identity_service.common.AccountActionPurpose;
import com.example.identity_service.config.AccountActionProperties;
import com.example.identity_service.entity.AccountActionToken;
import com.example.identity_service.entity.User;
import com.example.identity_service.event.NotificationEvent;
import com.example.identity_service.event.UserEvent;
import com.example.identity_service.exception.AccountNotFoundException;
import com.example.identity_service.exception.EmailAlreadyExistsException;
import com.example.identity_service.exception.InvalidAccountActionTokenException;
import com.example.identity_service.exception.InvalidCurrentPasswordException;
import com.example.identity_service.exception.PasswordNotSetException;
import com.example.identity_service.exception.InvalidStatusChangeException;
import com.example.identity_service.exception.OwnRoleChangeException;
import com.example.identity_service.exception.OwnStatusChangeException;
import com.example.identity_service.exception.PhoneNumberAlreadyExistsException;
import com.example.identity_service.exception.UserDeletedException;
import com.example.identity_service.exception.UserNotFoundException;
import com.example.identity_service.exception.UserSuspendedException;
import com.example.identity_service.outbox.OutboxService;
import com.example.identity_service.repository.UserExternalIdentityRepository;
import com.example.identity_service.repository.UserRepository;
import com.example.identity_service.service.mapper.UserMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.List;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class UserServiceTest {

    private static final UUID USER_ID = UUID.randomUUID();
    private static final UUID ADMIN_ID = UUID.randomUUID();

    @Mock private UserRepository userRepository;
    @Mock private UserMapper userMapper;
    @Mock private PasswordEncoder passwordEncoder;
    @Mock private RefreshTokenService refreshTokenService;
    @Mock private OutboxService outboxService;
    @Mock private UserExternalIdentityRepository userExternalIdentityRepository;
    @Mock private AccountActionTokenService accountActionTokenService;
    @Mock private EmailVerificationService emailVerificationService;
    @Spy private AccountActionProperties accountActionProperties = new AccountActionProperties(
            Duration.ofMinutes(30), Duration.ofHours(24), Duration.ofMinutes(1), "http://localhost:4200/account/delete/confirm",
            "http://localhost:4200/account/email/confirm", "http://localhost:4200/verify-email");

    @InjectMocks private UserService userService;

    @Test
    void getCurrentUser_returnsMappedUser() {
        var user = user(UserStatus.ACTIVE);
        var expected = new UserResponseDto(USER_ID.toString(), "Jane", "Doe", "jane.doe@gmail.com", List.of("USER"), null, UserStatus.ACTIVE, false);
        when(userRepository.findById(USER_ID)).thenReturn(Optional.of(user));
        when(userMapper.toUserResponse(user)).thenReturn(expected);

        assertThat(userService.getCurrentUser(USER_ID)).isSameAs(expected);
    }

    @Test
    void getCurrentUser_throwsAccountNotFound_whenUserNoLongerExists() {
        when(userRepository.findById(USER_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> userService.getCurrentUser(USER_ID))
                .isInstanceOf(AccountNotFoundException.class);
    }

    @Test
    void getCurrentUser_throwsSuspended_whenUserIsNotActive() {
        when(userRepository.findById(USER_ID)).thenReturn(Optional.of(user(UserStatus.SUSPENDED)));

        assertThatThrownBy(() -> userService.getCurrentUser(USER_ID))
                .isInstanceOf(UserSuspendedException.class);
    }

    @Test
    @SuppressWarnings("unchecked")
    void getUsers_returnsMappedPageSortedNewestFirst() {
        var user = user(UserStatus.ACTIVE);
        var dto = new UserResponseDto(USER_ID.toString(), "Jane", "Doe", "jane.doe@gmail.com", List.of("USER"), null, UserStatus.ACTIVE, false);
        var pageable = ArgumentCaptor.forClass(Pageable.class);
        when(userRepository.findAll(any(Specification.class), pageable.capture()))
                .thenAnswer(inv -> new PageImpl<>(List.of(user), inv.getArgument(1), 41));
        when(userMapper.toUserResponse(user)).thenReturn(dto);

        var result = userService.getUsers(UserStatus.ACTIVE, Role.USER, "jane", 2, 20);

        assertThat(result.content()).containsExactly(dto);
        assertThat(result.page()).isEqualTo(2);
        assertThat(result.size()).isEqualTo(20);
        assertThat(result.totalElements()).isEqualTo(41);
        assertThat(result.totalPages()).isEqualTo(3);
        assertThat(pageable.getValue().getSort())
                .isEqualTo(Sort.by(Sort.Order.desc("createdAt"), Sort.Order.asc("id")));
        verify(userMapper).toUserResponse(user);
    }

    @Test
    void getUserById_returnsMappedUser_evenWhenSuspended() {
        var user = user(UserStatus.SUSPENDED);
        var expected = new UserResponseDto(USER_ID.toString(), "Jane", "Doe", "jane.doe@gmail.com", List.of("USER"), null, UserStatus.ACTIVE, false);
        when(userRepository.findById(USER_ID)).thenReturn(Optional.of(user));
        when(userMapper.toUserResponse(user)).thenReturn(expected);

        assertThat(userService.getUserById(USER_ID)).isSameAs(expected);
    }

    @Test
    void getUserById_throwsUserNotFound_whenMissing() {
        when(userRepository.findById(USER_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> userService.getUserById(USER_ID))
                .isInstanceOf(UserNotFoundException.class);
    }

    @Test
    void updateUserStatus_suspendsUserAndRevokesRefreshTokens() {
        var user = user(UserStatus.ACTIVE);
        when(userRepository.findById(USER_ID)).thenReturn(Optional.of(user));

        userService.updateUserStatus(ADMIN_ID, USER_ID, UserStatus.SUSPENDED);

        assertThat(user.getStatus()).isEqualTo(UserStatus.SUSPENDED);
        verify(refreshTokenService).revokeAllFor(USER_ID);
        verifyStatusChangedEvent(UserStatus.SUSPENDED);
    }

    @Test
    void updateUserStatus_reactivatesUserWithoutRevokingTokens() {
        var user = user(UserStatus.SUSPENDED);
        when(userRepository.findById(USER_ID)).thenReturn(Optional.of(user));

        userService.updateUserStatus(ADMIN_ID, USER_ID, UserStatus.ACTIVE);

        assertThat(user.getStatus()).isEqualTo(UserStatus.ACTIVE);
        verify(refreshTokenService, never()).revokeAllFor(any());
        verifyStatusChangedEvent(UserStatus.ACTIVE);
    }

    @Test
    void updateUserStatus_doesNothing_whenStatusIsUnchanged() {
        var user = user(UserStatus.SUSPENDED);
        when(userRepository.findById(USER_ID)).thenReturn(Optional.of(user));

        userService.updateUserStatus(ADMIN_ID, USER_ID, UserStatus.SUSPENDED);

        verify(refreshTokenService, never()).revokeAllFor(any());
        verify(outboxService, never()).saveUserEvent(any());
    }

    @Test
    void updateUserStatus_throwsUserNotFound_whenMissing() {
        when(userRepository.findById(USER_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> userService.updateUserStatus(ADMIN_ID, USER_ID, UserStatus.SUSPENDED))
                .isInstanceOf(UserNotFoundException.class);
    }

    @Test
    void updateUserStatus_throws_whenAdminChangesOwnStatus() {
        assertThatThrownBy(() -> userService.updateUserStatus(ADMIN_ID, ADMIN_ID, UserStatus.SUSPENDED))
                .isInstanceOf(OwnStatusChangeException.class);

        verify(userRepository, never()).findById(any());
        verify(refreshTokenService, never()).revokeAllFor(any());
    }

    @Test
    void updateCurrentUser_updatesOnlyProvidedFields() {
        var user = user(UserStatus.ACTIVE);
        when(userRepository.findById(USER_ID)).thenReturn(Optional.of(user));
        when(userRepository.existsByPhoneNumber("0707127309")).thenReturn(false);

        userService.updateCurrentUser(USER_ID, new UpdateUserRequestDto(" Janet ", null, "0707127309"));

        assertThat(user.getFirstName()).isEqualTo("Janet");
        assertThat(user.getLastName()).isEqualTo("Doe");
        assertThat(user.getEmail()).isEqualTo("jane.doe@gmail.com");
        assertThat(user.getPhoneNumber()).isEqualTo("0707127309");
        verify(userMapper).toUserResponse(user);
    }

    @Test
    void updateCurrentUser_savesUserUpdatedEventWithNewState_whenSomethingChanged() {
        var user = user(UserStatus.ACTIVE);
        when(userRepository.findById(USER_ID)).thenReturn(Optional.of(user));

        userService.updateCurrentUser(USER_ID, new UpdateUserRequestDto("Janet", null, null));

        var captor = ArgumentCaptor.forClass(UserEvent.class);
        verify(outboxService).saveUserEvent(captor.capture());
        var event = captor.getValue();
        assertThat(event.eventType()).isEqualTo(UserEvent.USER_UPDATED);
        assertThat(event.eventId()).isNotNull();
        assertThat(event.occurredAt()).isNotNull();
        assertThat(event.userId()).isEqualTo(USER_ID);
        assertThat(event.firstName()).isEqualTo("Janet");
        assertThat(event.lastName()).isEqualTo("Doe");
        assertThat(event.email()).isEqualTo("jane.doe@gmail.com");
    }

    @Test
    void updateCurrentUser_savesNoEvent_whenNothingChanged() {
        var user = user(UserStatus.ACTIVE);
        when(userRepository.findById(USER_ID)).thenReturn(Optional.of(user));

        userService.updateCurrentUser(USER_ID, new UpdateUserRequestDto(" Jane ", "Doe", null));

        verify(outboxService, never()).saveUserEvent(any());
    }

    @Test
    void requestEmailChange_queuesConfirmationToCurrentAddress_withoutChangingEmail() {
        var user = user(UserStatus.ACTIVE);
        when(userRepository.findById(USER_ID)).thenReturn(Optional.of(user));
        when(accountActionTokenService.create(user, AccountActionPurpose.CHANGE_EMAIL, "janet@gmail.com"))
                .thenReturn(Optional.of("raw-token"));

        userService.requestEmailChange(USER_ID, " Janet@Gmail.com ");

        assertThat(user.getEmail()).isEqualTo("jane.doe@gmail.com");
        var captor = ArgumentCaptor.forClass(NotificationEvent.class);
        verify(outboxService).saveNotification(captor.capture());
        var notification = captor.getValue();
        assertThat(notification.type()).isEqualTo(NotificationEvent.CONFIRM_EMAIL_CHANGE);
        assertThat(notification.recipientId()).isEqualTo(USER_ID);
        assertThat(notification.payload())
                .containsEntry("firstName", "Jane")
                .containsEntry("newEmail", "janet@gmail.com")
                .containsEntry("confirmUrl", "http://localhost:4200/account/email/confirm?token=raw-token")
                .containsEntry("expiresInMinutes", 30L);
    }

    @Test
    void requestEmailChange_doesNothing_whenEmailIsUnchanged() {
        when(userRepository.findById(USER_ID)).thenReturn(Optional.of(user(UserStatus.ACTIVE)));

        userService.requestEmailChange(USER_ID, "Jane.Doe@Gmail.com");

        verify(accountActionTokenService, never()).create(any(), any(), any());
        verify(outboxService, never()).saveNotification(any());
    }

    @Test
    void requestEmailChange_throwsConflict_whenEmailTaken() {
        when(userRepository.findById(USER_ID)).thenReturn(Optional.of(user(UserStatus.ACTIVE)));
        when(userRepository.existsByEmail("taken@gmail.com")).thenReturn(true);

        assertThatThrownBy(() -> userService.requestEmailChange(USER_ID, "taken@gmail.com"))
                .isInstanceOf(EmailAlreadyExistsException.class);

        verify(accountActionTokenService, never()).create(any(), any(), any());
    }

    @Test
    void requestEmailChange_sendsNothing_whenALinkWasJustSent() {
        var user = user(UserStatus.ACTIVE);
        when(userRepository.findById(USER_ID)).thenReturn(Optional.of(user));
        when(accountActionTokenService.create(user, AccountActionPurpose.CHANGE_EMAIL, "janet@gmail.com"))
                .thenReturn(Optional.empty());

        userService.requestEmailChange(USER_ID, "janet@gmail.com");

        verify(outboxService, never()).saveNotification(any());
    }

    @Test
    void confirmEmailChange_changesEmailAndSavesUserUpdatedEvent() {
        var user = user(UserStatus.ACTIVE);
        when(accountActionTokenService.consume("raw-token", AccountActionPurpose.CHANGE_EMAIL))
                .thenReturn(emailChangeToken(user, "janet@gmail.com"));

        userService.confirmEmailChange("raw-token");

        assertThat(user.getEmail()).isEqualTo("janet@gmail.com");
        var captor = ArgumentCaptor.forClass(UserEvent.class);
        verify(outboxService).saveUserEvent(captor.capture());
        assertThat(captor.getValue().eventType()).isEqualTo(UserEvent.USER_UPDATED);
        assertThat(captor.getValue().email()).isEqualTo("janet@gmail.com");
    }

    @Test
    void confirmEmailChange_marksNewEmailUnverifiedAndSendsVerification() {
        var user = user(UserStatus.ACTIVE);
        user.setEmailVerifiedAt(Instant.now());
        when(accountActionTokenService.consume("raw-token", AccountActionPurpose.CHANGE_EMAIL))
                .thenReturn(emailChangeToken(user, "janet@gmail.com"));

        userService.confirmEmailChange("raw-token");

        assertThat(user.isEmailVerified()).isFalse();
        verify(emailVerificationService).sendVerification(user);
    }

    @Test
    void requestEmailVerification_sendsVerificationToActiveUser() {
        var user = user(UserStatus.ACTIVE);
        when(userRepository.findById(USER_ID)).thenReturn(Optional.of(user));

        userService.requestEmailVerification(USER_ID);

        verify(emailVerificationService).sendVerification(user);
    }

    @Test
    void requestEmailVerification_throws_whenUserIsSuspended() {
        when(userRepository.findById(USER_ID)).thenReturn(Optional.of(user(UserStatus.SUSPENDED)));

        assertThatThrownBy(() -> userService.requestEmailVerification(USER_ID))
                .isInstanceOf(UserSuspendedException.class);

        verify(emailVerificationService, never()).sendVerification(any());
    }

    @Test
    void confirmEmailChange_throwsConflict_whenEmailWasTakenMeanwhile() {
        var user = user(UserStatus.ACTIVE);
        when(accountActionTokenService.consume("raw-token", AccountActionPurpose.CHANGE_EMAIL))
                .thenReturn(emailChangeToken(user, "janet@gmail.com"));
        when(userRepository.existsByEmail("janet@gmail.com")).thenReturn(true);

        assertThatThrownBy(() -> userService.confirmEmailChange("raw-token"))
                .isInstanceOf(EmailAlreadyExistsException.class);

        assertThat(user.getEmail()).isEqualTo("jane.doe@gmail.com");
        verify(outboxService, never()).saveUserEvent(any());
    }

    @Test
    void confirmEmailChange_throws_whenTokenIsInvalid() {
        when(accountActionTokenService.consume("bad-token", AccountActionPurpose.CHANGE_EMAIL))
                .thenThrow(new InvalidAccountActionTokenException());

        assertThatThrownBy(() -> userService.confirmEmailChange("bad-token"))
                .isInstanceOf(InvalidAccountActionTokenException.class);

        verify(outboxService, never()).saveUserEvent(any());
    }

    private AccountActionToken emailChangeToken(User user, String newEmail) {
        return AccountActionToken.builder().user(user).purpose(AccountActionPurpose.CHANGE_EMAIL).newEmail(newEmail).build();
    }

    @Test
    void updateCurrentUser_throwsConflict_whenPhoneTaken() {
        when(userRepository.findById(USER_ID)).thenReturn(Optional.of(user(UserStatus.ACTIVE)));
        when(userRepository.existsByPhoneNumber("0711000000")).thenReturn(true);

        assertThatThrownBy(() -> userService.updateCurrentUser(USER_ID,
                new UpdateUserRequestDto(null, null, "0711000000")))
                .isInstanceOf(PhoneNumberAlreadyExistsException.class);
    }

    @Test
    void updateCurrentUser_throwsSuspended_whenUserIsNotActive() {
        when(userRepository.findById(USER_ID)).thenReturn(Optional.of(user(UserStatus.SUSPENDED)));

        assertThatThrownBy(() -> userService.updateCurrentUser(USER_ID,
                new UpdateUserRequestDto("Janet", null, null)))
                .isInstanceOf(UserSuspendedException.class);
    }

    @Test
    void updateUserRoles_replacesRolesAndReturnsMappedUser() {
        var user = user(UserStatus.ACTIVE);
        user.getRoles().add(Role.RIDER);
        var expected = new UserResponseDto(USER_ID.toString(), "Jane", "Doe", "jane.doe@gmail.com", List.of("ADMIN", "USER"), null, UserStatus.ACTIVE, false);
        when(userRepository.findById(USER_ID)).thenReturn(Optional.of(user));
        when(userMapper.toUserResponse(user)).thenReturn(expected);

        var result = userService.updateUserRoles(ADMIN_ID, USER_ID, Set.of(Role.USER, Role.ADMIN));

        assertThat(result).isSameAs(expected);
        assertThat(user.getRoles()).containsExactlyInAnyOrder(Role.USER, Role.ADMIN);
    }

    @Test
    void updateUserRoles_throwsUserNotFound_whenMissing() {
        when(userRepository.findById(USER_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> userService.updateUserRoles(ADMIN_ID, USER_ID, Set.of(Role.ADMIN)))
                .isInstanceOf(UserNotFoundException.class);
    }

    @Test
    void updateUserRoles_throws_whenAdminChangesOwnRoles() {
        assertThatThrownBy(() -> userService.updateUserRoles(ADMIN_ID, ADMIN_ID, Set.of(Role.USER)))
                .isInstanceOf(OwnRoleChangeException.class);

        verify(userRepository, never()).findById(any());
    }

    @Test
    void requestAccountDeletion_queuesConfirmationEmailWithLink() {
        var user = user(UserStatus.ACTIVE);
        when(userRepository.findById(USER_ID)).thenReturn(Optional.of(user));
        when(accountActionTokenService.create(user, AccountActionPurpose.DELETE_ACCOUNT, null)).thenReturn(Optional.of("raw-token"));

        userService.requestAccountDeletion(USER_ID);

        var captor = ArgumentCaptor.forClass(NotificationEvent.class);
        verify(outboxService).saveNotification(captor.capture());
        var notification = captor.getValue();
        assertThat(notification.type()).isEqualTo(NotificationEvent.CONFIRM_ACCOUNT_DELETION);
        assertThat(notification.recipientId()).isEqualTo(USER_ID);
        assertThat(notification.payload())
                .containsEntry("firstName", "Jane")
                .containsEntry("confirmUrl", "http://localhost:4200/account/delete/confirm?token=raw-token")
                .containsEntry("expiresInMinutes", 30L);
        assertThat(user.getStatus()).isEqualTo(UserStatus.ACTIVE);
    }

    @Test
    void requestAccountDeletion_sendsNothing_whenALinkWasJustSent() {
        var user = user(UserStatus.ACTIVE);
        when(userRepository.findById(USER_ID)).thenReturn(Optional.of(user));
        when(accountActionTokenService.create(user, AccountActionPurpose.DELETE_ACCOUNT, null)).thenReturn(Optional.empty());

        userService.requestAccountDeletion(USER_ID);

        verify(outboxService, never()).saveNotification(any());
    }

    @Test
    void requestAccountDeletion_throwsSuspended_whenUserIsSuspended() {
        when(userRepository.findById(USER_ID)).thenReturn(Optional.of(user(UserStatus.SUSPENDED)));

        assertThatThrownBy(() -> userService.requestAccountDeletion(USER_ID))
                .isInstanceOf(UserSuspendedException.class);

        verify(accountActionTokenService, never()).create(any(), any(), any());
    }

    @Test
    void confirmAccountDeletion_anonymisesUserAndRevokesSessions() {
        var user = user(UserStatus.ACTIVE);
        user.setPhoneNumber("+254707127309");
        user.getRoles().add(Role.USER);
        when(accountActionTokenService.consume("raw-token", AccountActionPurpose.DELETE_ACCOUNT)).thenReturn(deleteToken(user));
        when(passwordEncoder.encode(anyString())).thenReturn("unusable-hash");

        userService.confirmAccountDeletion("raw-token");

        assertThat(user.getEmail()).isEqualTo("deleted-" + USER_ID + "@deleted.invalid");
        assertThat(user.getPhoneNumber()).isNull();
        assertThat(user.getFirstName()).isEqualTo("Deleted");
        assertThat(user.getLastName()).isEqualTo("User");
        assertThat(user.getPasswordHash()).isEqualTo("unusable-hash");
        assertThat(user.getRoles()).isEmpty();
        assertThat(user.getStatus()).isEqualTo(UserStatus.DELETED);
        assertThat(user.getDeletedAt()).isNotNull();
        verify(refreshTokenService).revokeAllFor(USER_ID);
        verify(userExternalIdentityRepository).deleteAllByUserId(USER_ID);
    }

    @Test
    void confirmAccountDeletion_savesUserDeletedEvent() {
        var user = user(UserStatus.ACTIVE);
        when(accountActionTokenService.consume("raw-token", AccountActionPurpose.DELETE_ACCOUNT)).thenReturn(deleteToken(user));

        userService.confirmAccountDeletion("raw-token");

        var captor = ArgumentCaptor.forClass(UserEvent.class);
        verify(outboxService).saveUserEvent(captor.capture());
        var event = captor.getValue();
        assertThat(event.eventType()).isEqualTo(UserEvent.USER_DELETED);
        assertThat(event.userId()).isEqualTo(USER_ID);
        assertThat(event.email()).isNull();
    }

    @Test
    void confirmAccountDeletion_throws_andChangesNothing_whenTokenIsInvalid() {
        when(accountActionTokenService.consume("bad-token", AccountActionPurpose.DELETE_ACCOUNT))
                .thenThrow(new InvalidAccountActionTokenException());

        assertThatThrownBy(() -> userService.confirmAccountDeletion("bad-token"))
                .isInstanceOf(InvalidAccountActionTokenException.class);

        verify(refreshTokenService, never()).revokeAllFor(any());
        verify(outboxService, never()).saveUserEvent(any());
    }

    private AccountActionToken deleteToken(User user) {
        return AccountActionToken.builder().user(user).purpose(AccountActionPurpose.DELETE_ACCOUNT).build();
    }

    @Test
    void getCurrentUser_throwsAccountNotFound_whenUserIsDeleted() {
        when(userRepository.findById(USER_ID)).thenReturn(Optional.of(user(UserStatus.DELETED)));

        assertThatThrownBy(() -> userService.getCurrentUser(USER_ID))
                .isInstanceOf(AccountNotFoundException.class);
    }

    @Test
    void updateUserStatus_rejectsDeletedStatus() {
        assertThatThrownBy(() -> userService.updateUserStatus(ADMIN_ID, USER_ID, UserStatus.DELETED))
                .isInstanceOf(InvalidStatusChangeException.class)
                .hasMessage("Accounts can only be deleted by their owner");

        verify(userRepository, never()).findById(any());
    }

    @Test
    void updateUserStatus_throwsUserDeleted_whenTargetIsDeleted() {
        var user = user(UserStatus.DELETED);
        when(userRepository.findById(USER_ID)).thenReturn(Optional.of(user));

        assertThatThrownBy(() -> userService.updateUserStatus(ADMIN_ID, USER_ID, UserStatus.ACTIVE))
                .isInstanceOf(UserDeletedException.class);

        assertThat(user.getStatus()).isEqualTo(UserStatus.DELETED);
        verify(outboxService, never()).saveUserEvent(any());
    }

    @Test
    void updateUserRoles_throwsUserDeleted_whenTargetIsDeleted() {
        var user = user(UserStatus.DELETED);
        when(userRepository.findById(USER_ID)).thenReturn(Optional.of(user));

        assertThatThrownBy(() -> userService.updateUserRoles(ADMIN_ID, USER_ID, Set.of(Role.ADMIN)))
                .isInstanceOf(UserDeletedException.class);

        assertThat(user.getRoles()).isEmpty();
    }

    @Test
    void changePassword_savesNewHashAndRevokesRefreshTokens() {
        var user = user(UserStatus.ACTIVE);
        when(userRepository.findById(USER_ID)).thenReturn(Optional.of(user));
        when(passwordEncoder.matches("OldPassw0rd!", "hashed")).thenReturn(true);
        when(passwordEncoder.encode("NewPassw0rd!")).thenReturn("new-hash");

        userService.changePassword(USER_ID, new ChangePasswordRequestDto("OldPassw0rd!", "NewPassw0rd!"));

        assertThat(user.getPasswordHash()).isEqualTo("new-hash");
        verify(refreshTokenService).revokeAllFor(USER_ID);
    }

    @Test
    void changePassword_savesUpdatedPasswordNotification() {
        var user = user(UserStatus.ACTIVE);
        when(userRepository.findById(USER_ID)).thenReturn(Optional.of(user));
        when(passwordEncoder.matches("OldPassw0rd!", "hashed")).thenReturn(true);

        userService.changePassword(USER_ID, new ChangePasswordRequestDto("OldPassw0rd!", "NewPassw0rd!"));

        var captor = ArgumentCaptor.forClass(NotificationEvent.class);
        verify(outboxService).saveNotification(captor.capture());
        var notification = captor.getValue();
        assertThat(notification.type()).isEqualTo(NotificationEvent.UPDATED_PASSWORD);
        assertThat(notification.eventId()).isNotNull();
        assertThat(notification.recipientId()).isEqualTo(USER_ID);
        assertThat(notification.payload()).containsEntry("firstName", "Jane").containsKey("changedAt");
    }

    @Test
    void changePassword_throws_whenCurrentPasswordIsWrong() {
        var user = user(UserStatus.ACTIVE);
        when(userRepository.findById(USER_ID)).thenReturn(Optional.of(user));
        when(passwordEncoder.matches("wrong", "hashed")).thenReturn(false);

        assertThatThrownBy(() -> userService.changePassword(USER_ID,
                new ChangePasswordRequestDto("wrong", "NewPassw0rd!")))
                .isInstanceOf(InvalidCurrentPasswordException.class)
                .hasMessage("Current password is incorrect");

        assertThat(user.getPasswordHash()).isEqualTo("hashed");
        verify(passwordEncoder, never()).encode(anyString());
        verify(refreshTokenService, never()).revokeAllFor(any());
        verify(outboxService, never()).saveNotification(any());
    }

    @Test
    void changePassword_throws_andChangesNothing_whenUserHasNoPassword() {
        var user = user(UserStatus.ACTIVE);
        user.setPasswordHash(null);
        when(userRepository.findById(USER_ID)).thenReturn(Optional.of(user));

        assertThatThrownBy(() -> userService.changePassword(USER_ID,
                new ChangePasswordRequestDto("anything", "NewPassw0rd!")))
                .isInstanceOf(PasswordNotSetException.class)
                .hasMessage("You don't have a password yet. Use 'Forgot password' to set one.");

        assertThat(user.getPasswordHash()).isNull();
        verify(passwordEncoder, never()).encode(anyString());
        verify(refreshTokenService, never()).revokeAllFor(any());
        verify(outboxService, never()).saveNotification(any());
    }

    @Test
    void changePassword_throwsSuspended_whenUserIsNotActive() {
        when(userRepository.findById(USER_ID)).thenReturn(Optional.of(user(UserStatus.SUSPENDED)));

        assertThatThrownBy(() -> userService.changePassword(USER_ID,
                new ChangePasswordRequestDto("OldPassw0rd!", "NewPassw0rd!")))
                .isInstanceOf(UserSuspendedException.class);

        verify(refreshTokenService, never()).revokeAllFor(any());
    }

    @Test
    void changePassword_throwsAccountNotFound_whenUserNoLongerExists() {
        when(userRepository.findById(USER_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> userService.changePassword(USER_ID,
                new ChangePasswordRequestDto("OldPassw0rd!", "NewPassw0rd!")))
                .isInstanceOf(AccountNotFoundException.class);
    }

    private User user(UserStatus status) {
        return User.builder()
                .id(USER_ID)
                .email("jane.doe@gmail.com")
                .firstName("Jane")
                .lastName("Doe")
                .passwordHash("hashed")
                .status(status)
                .build();
    }

    private void verifyStatusChangedEvent(UserStatus status) {
        var captor = ArgumentCaptor.forClass(UserEvent.class);
        verify(outboxService).saveUserEvent(captor.capture());
        var event = captor.getValue();
        assertThat(event.eventType()).isEqualTo(UserEvent.USER_STATUS_CHANGED);
        assertThat(event.userId()).isEqualTo(USER_ID);
        assertThat(event.status()).isEqualTo(status);
    }
}
