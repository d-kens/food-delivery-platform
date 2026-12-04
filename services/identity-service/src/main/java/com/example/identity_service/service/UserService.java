package com.example.identity_service.service;

import com.example.identity_service.common.AccountActionPurpose;
import com.example.identity_service.common.Emails;
import com.example.identity_service.common.Role;
import com.example.identity_service.common.UserStatus;
import com.example.identity_service.dto.ChangePasswordRequestDto;
import com.example.identity_service.dto.PageResponseDto;
import com.example.identity_service.dto.UpdateUserRequestDto;
import com.example.identity_service.dto.UserResponseDto;
import com.example.identity_service.config.AccountActionProperties;
import com.example.identity_service.entity.User;
import com.example.identity_service.event.NotificationEvent;
import com.example.identity_service.event.UserEvent;
import com.example.identity_service.exception.AccountNotFoundException;
import com.example.identity_service.exception.EmailAlreadyExistsException;
import com.example.identity_service.exception.InvalidCurrentPasswordException;
import com.example.identity_service.exception.InvalidStatusChangeException;
import com.example.identity_service.exception.OwnRoleChangeException;
import com.example.identity_service.exception.OwnStatusChangeException;
import com.example.identity_service.exception.PhoneNumberAlreadyExistsException;
import com.example.identity_service.exception.PasswordNotSetException;
import com.example.identity_service.exception.UserDeletedException;
import com.example.identity_service.exception.UserNotFoundException;
import com.example.identity_service.exception.UserSuspendedException;
import com.example.identity_service.outbox.OutboxService;
import com.example.identity_service.repository.UserExternalIdentityRepository;
import com.example.identity_service.repository.UserRepository;
import com.example.identity_service.service.mapper.UserMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.util.UriComponentsBuilder;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;

import static com.example.identity_service.repository.UserSpecifications.hasRole;
import static com.example.identity_service.repository.UserSpecifications.hasStatus;
import static com.example.identity_service.repository.UserSpecifications.matchesSearch;

@Service
@RequiredArgsConstructor
public class UserService {

    private final UserRepository userRepository;
    private final UserMapper userMapper;
    private final PasswordEncoder passwordEncoder;
    private final RefreshTokenService refreshTokenService;
    private final OutboxService outboxService;
    private final UserExternalIdentityRepository userExternalIdentityRepository;
    private final AccountActionTokenService accountActionTokenService;
    private final AccountActionProperties accountActionProperties;
    private final EmailVerificationService emailVerificationService;

    @Transactional(readOnly = true)
    public UserResponseDto getCurrentUser(final UUID userId) {
        return userMapper.toUserResponse(findActiveUser(userId));
    }

    @Transactional
    public UserResponseDto updateCurrentUser(final UUID userId, final UpdateUserRequestDto request) {
        var user = findActiveUser(userId);
        var changed = false;

        if (request.phoneNumber() != null && !request.phoneNumber().equals(user.getPhoneNumber())) {
            if (userRepository.existsByPhoneNumber(request.phoneNumber())) {
                throw new PhoneNumberAlreadyExistsException();
            }
            user.setPhoneNumber(request.phoneNumber());
            changed = true;
        }

        if (request.firstName() != null && !request.firstName().trim().equals(user.getFirstName())) {
            user.setFirstName(request.firstName().trim());
            changed = true;
        }

        if (request.lastName() != null && !request.lastName().trim().equals(user.getLastName())) {
            user.setLastName(request.lastName().trim());
            changed = true;
        }

        if (changed) {
            outboxService.saveUserEvent(UserEvent.updated(user));
        }

        return userMapper.toUserResponse(user);
    }

    @Transactional
    public void changePassword(final UUID userId, final ChangePasswordRequestDto request) {
        var user = findActiveUser(userId);

        if (user.getPasswordHash() == null) {
            throw new PasswordNotSetException();
        }

        if (!passwordEncoder.matches(request.currentPassword(), user.getPasswordHash())) {
            throw new InvalidCurrentPasswordException("Current password is incorrect");
        }

        user.setPasswordHash(passwordEncoder.encode(request.newPassword()));
        refreshTokenService.revokeAllFor(userId);
        outboxService.saveNotification(NotificationEvent.updatedPassword(user));
    }

    @Transactional(readOnly = true)
    public PageResponseDto<UserResponseDto> getUsers(
            final UserStatus status, final Role role, final String search, final int page, final int size) {
        var pageable = PageRequest.of(page, size, Sort.by(Sort.Order.desc("createdAt"), Sort.Order.asc("id")));
        var spec = hasStatus(status).and(hasRole(role)).and(matchesSearch(search));

        return PageResponseDto.from(userRepository.findAll(spec, pageable).map(userMapper::toUserResponse));
    }

    @Transactional(readOnly = true)
    public UserResponseDto getUserById(final UUID userId) {
        return userRepository.findById(userId)
                .map(userMapper::toUserResponse)
                .orElseThrow(UserNotFoundException::new);
    }

    @Transactional
    public void updateUserStatus(final UUID actorId, final UUID userId, final UserStatus status) {
        if (status == UserStatus.DELETED) {
            throw new InvalidStatusChangeException("Accounts can only be deleted by their owner");
        }

        if (actorId.equals(userId)) {
            throw new OwnStatusChangeException();
        }

        var user = findNotDeletedUser(userId);

        if (user.getStatus() == status) {
            return;
        }

        user.setStatus(status);

        if (status != UserStatus.ACTIVE) {
            refreshTokenService.revokeAllFor(userId);
        }

        outboxService.saveUserEvent(UserEvent.statusChanged(userId, status));
    }

    @Transactional
    public UserResponseDto updateUserRoles(final UUID actorId, final UUID userId, final Set<Role> roles) {
        if (actorId.equals(userId)) {
            throw new OwnRoleChangeException();
        }

        var user = findNotDeletedUser(userId);

        user.getRoles().clear();
        user.getRoles().addAll(roles);

        return userMapper.toUserResponse(user);
    }

    @Transactional
    public void requestEmailChange(final UUID userId, final String newEmail) {
        var user = findActiveUser(userId);
        var email = Emails.normalize(newEmail);

        if (email.equals(user.getEmail())) {
            return;
        }

        if (userRepository.existsByEmail(email)) {
            throw new EmailAlreadyExistsException();
        }

        accountActionTokenService.create(user, AccountActionPurpose.CHANGE_EMAIL, email).ifPresent(rawToken -> {
            var confirmUrl = UriComponentsBuilder.fromUriString(accountActionProperties.emailConfirmUrl())
                    .queryParam("token", rawToken)
                    .toUriString();
            outboxService.saveNotification(NotificationEvent.confirmEmailChange(
                    user, email, confirmUrl, accountActionProperties.ttl().toMinutes()));
        });
    }

    @Transactional
    public void confirmEmailChange(final String rawToken) {
        var token = accountActionTokenService.consume(rawToken, AccountActionPurpose.CHANGE_EMAIL);
        var user = token.getUser();

        if (userRepository.existsByEmail(token.getNewEmail())) {
            throw new EmailAlreadyExistsException();
        }

        user.setEmail(token.getNewEmail());
        user.setEmailVerifiedAt(null);
        outboxService.saveUserEvent(UserEvent.updated(user));
        emailVerificationService.sendVerification(user);
    }

    @Transactional
    public void requestEmailVerification(final UUID userId) {
        emailVerificationService.sendVerification(findActiveUser(userId));
    }

    @Transactional
    public void requestAccountDeletion(final UUID userId) {
        var user = findActiveUser(userId);

        accountActionTokenService.create(user, AccountActionPurpose.DELETE_ACCOUNT, null).ifPresent(rawToken -> {
            var confirmUrl = UriComponentsBuilder.fromUriString(accountActionProperties.deleteConfirmUrl())
                    .queryParam("token", rawToken)
                    .toUriString();
            outboxService.saveNotification(NotificationEvent.confirmAccountDeletion(
                    user, confirmUrl, accountActionProperties.ttl().toMinutes()));
        });
    }

    @Transactional
    public void confirmAccountDeletion(final String rawToken) {
        var user = accountActionTokenService.consume(rawToken, AccountActionPurpose.DELETE_ACCOUNT).getUser();
        var userId = user.getId();

        user.setEmail("deleted-" + userId + "@deleted.invalid");
        user.setPhoneNumber(null);
        user.setFirstName("Deleted");
        user.setLastName("User");
        user.setPasswordHash(passwordEncoder.encode(UUID.randomUUID().toString()));
        user.getRoles().clear();
        user.setStatus(UserStatus.DELETED);
        user.setDeletedAt(Instant.now());

        refreshTokenService.revokeAllFor(userId);
        userExternalIdentityRepository.deleteAllByUserId(userId);
        outboxService.saveUserEvent(UserEvent.deleted(userId));
    }

    private User findNotDeletedUser(final UUID userId) {
        var user = userRepository.findById(userId)
                .orElseThrow(UserNotFoundException::new);

        if (user.getStatus() == UserStatus.DELETED) {
            throw new UserDeletedException();
        }

        return user;
    }

    private User findActiveUser(final UUID userId) {
        var user = userRepository.findById(userId)
                .filter(found -> found.getStatus() != UserStatus.DELETED)
                .orElseThrow(AccountNotFoundException::new);

        if (user.getStatus() != UserStatus.ACTIVE) {
            throw new UserSuspendedException();
        }

        return user;
    }

}
