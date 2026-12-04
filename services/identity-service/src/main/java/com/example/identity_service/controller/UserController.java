package com.example.identity_service.controller;

import com.example.identity_service.common.Role;
import com.example.identity_service.common.UserStatus;
import com.example.identity_service.dto.ChangeEmailRequestDto;
import com.example.identity_service.dto.ChangePasswordRequestDto;
import com.example.identity_service.dto.ConfirmAccountActionRequestDto;
import com.example.identity_service.dto.PageResponseDto;
import com.example.identity_service.dto.UpdateUserRequestDto;
import com.example.identity_service.dto.UpdateUserRolesRequestDto;
import com.example.identity_service.dto.UpdateUserStatusRequestDto;
import com.example.identity_service.dto.UserResponseDto;
import com.example.identity_service.security.AuthCookieService;
import com.example.identity_service.service.UserService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequiredArgsConstructor
@RequestMapping("/users")
public class UserController {

    private final UserService userService;
    private final AuthCookieService authCookieService;

    @GetMapping
    public PageResponseDto<UserResponseDto> getUsers(
            @RequestParam(required = false) final UserStatus status,
            @RequestParam(required = false) final Role role,
            @RequestParam(required = false) final String search,
            @RequestParam(defaultValue = "0") @Min(0) final int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) final int size) {
        return userService.getUsers(status, role, search, page, size);
    }

    @GetMapping("me")
    public UserResponseDto me(@AuthenticationPrincipal final Jwt jwt) {
        return userService.getCurrentUser(UUID.fromString(jwt.getSubject()));
    }

    @PatchMapping("me")
    public UserResponseDto updateMe(
            @AuthenticationPrincipal final Jwt jwt,
            @Valid @RequestBody final UpdateUserRequestDto request) {
        return userService.updateCurrentUser(UUID.fromString(jwt.getSubject()), request);
    }

    @PostMapping("me/email")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public void changeEmail(
            @AuthenticationPrincipal final Jwt jwt,
            @Valid @RequestBody final ChangeEmailRequestDto request) {
        userService.requestEmailChange(UUID.fromString(jwt.getSubject()), request.newEmail());
    }

    @PostMapping("me/email/verification")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public void requestEmailVerification(@AuthenticationPrincipal final Jwt jwt) {
        userService.requestEmailVerification(UUID.fromString(jwt.getSubject()));
    }

    @PostMapping("me/email/confirm")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void confirmEmailChange(@Valid @RequestBody final ConfirmAccountActionRequestDto request) {
        userService.confirmEmailChange(request.token());
    }

    @PatchMapping("me/password")
    public ResponseEntity<Void> changePassword(
            @AuthenticationPrincipal final Jwt jwt,
            @Valid @RequestBody final ChangePasswordRequestDto request) {
        userService.changePassword(UUID.fromString(jwt.getSubject()), request);

        return ResponseEntity.noContent()
                .header(HttpHeaders.SET_COOKIE, authCookieService.clearedCookies())
                .build();
    }

    @DeleteMapping("me")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public void deleteMe(@AuthenticationPrincipal final Jwt jwt) {
        userService.requestAccountDeletion(UUID.fromString(jwt.getSubject()));
    }

    @PostMapping("me/delete/confirm")
    public ResponseEntity<Void> confirmDeleteMe(@Valid @RequestBody final ConfirmAccountActionRequestDto request) {
        userService.confirmAccountDeletion(request.token());

        return ResponseEntity.noContent()
                .header(HttpHeaders.SET_COOKIE, authCookieService.clearedCookies())
                .build();
    }

    @GetMapping("{id}")
    public UserResponseDto getUserById(@PathVariable final UUID id) {
        return userService.getUserById(id);
    }

    @PatchMapping("{id}/status")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void updateStatus(
            @AuthenticationPrincipal final Jwt jwt,
            @PathVariable final UUID id,
            @Valid @RequestBody final UpdateUserStatusRequestDto request) {
        userService.updateUserStatus(UUID.fromString(jwt.getSubject()), id, request.status());
    }

    @PutMapping("{id}/roles")
    public UserResponseDto updateRoles(
            @AuthenticationPrincipal final Jwt jwt,
            @PathVariable final UUID id,
            @Valid @RequestBody final UpdateUserRolesRequestDto request) {
        return userService.updateUserRoles(UUID.fromString(jwt.getSubject()), id, request.roles());
    }
}
