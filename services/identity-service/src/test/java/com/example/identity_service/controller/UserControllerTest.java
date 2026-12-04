package com.example.identity_service.controller;

import com.example.identity_service.common.Role;
import com.example.identity_service.common.UserStatus;
import com.example.identity_service.config.SecurityConfig;
import com.example.identity_service.security.GoogleLoginFailureHandler;
import com.example.identity_service.security.GoogleLoginSuccessHandler;
import com.example.identity_service.dto.ChangePasswordRequestDto;
import com.example.identity_service.dto.UpdateUserRequestDto;
import com.example.identity_service.dto.UserResponseDto;
import com.example.identity_service.security.AuthCookieService;
import com.example.identity_service.exception.EmailAlreadyExistsException;
import com.example.identity_service.exception.InvalidAccountActionTokenException;
import com.example.identity_service.exception.InvalidCurrentPasswordException;
import com.example.identity_service.exception.InvalidStatusChangeException;
import com.example.identity_service.exception.OwnRoleChangeException;
import com.example.identity_service.exception.OwnStatusChangeException;
import com.example.identity_service.exception.PhoneNumberAlreadyExistsException;
import com.example.identity_service.exception.UserDeletedException;
import com.example.identity_service.exception.UserNotFoundException;
import com.example.identity_service.dto.PageResponseDto;
import com.example.identity_service.service.UserService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.hamcrest.Matchers.hasItems;
import static org.hamcrest.Matchers.startsWith;
import static org.mockito.ArgumentMatchers.any;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.mockito.Mockito.doThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(UserController.class)
@Import(SecurityConfig.class)
class UserControllerTest {

    private static final String USERS_URL = "/users";
    private static final UUID ADMIN_ID = UUID.randomUUID();

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private UserService userService;

    @MockitoBean
    private JwtDecoder jwtDecoder;

    @MockitoBean
    private GoogleLoginSuccessHandler googleLoginSuccessHandler;

    @MockitoBean
    private GoogleLoginFailureHandler googleLoginFailureHandler;

    @MockitoBean
    private AuthCookieService authCookieService;

    @BeforeEach
    void stubClearedCookies() {
        when(authCookieService.clearedCookies()).thenReturn(new String[] {
                "access_token=; Path=/; Max-Age=0", "refresh_token=; Path=/auth; Max-Age=0"});
    }

    @Test
    void getUsers_returnsPage_forAdmin() throws Exception {
        var user = new UserResponseDto("id-1", "Jane", "Doe", "jane.doe@gmail.com", List.of("USER"), null, UserStatus.ACTIVE, false);
        when(userService.getUsers(UserStatus.SUSPENDED, Role.RIDER, "jane", 1, 10))
                .thenReturn(new PageResponseDto<>(List.of(user), 1, 10, 11, 2));

        mockMvc.perform(get(USERS_URL)
                        .param("status", "SUSPENDED")
                        .param("role", "RIDER")
                        .param("search", "jane")
                        .param("page", "1")
                        .param("size", "10")
                        .with(admin()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].userId").value("id-1"))
                .andExpect(jsonPath("$.content[0].email").value("jane.doe@gmail.com"))
                .andExpect(jsonPath("$.content[0].roles[0]").value("USER"))
                .andExpect(jsonPath("$.page").value(1))
                .andExpect(jsonPath("$.size").value(10))
                .andExpect(jsonPath("$.totalElements").value(11))
                .andExpect(jsonPath("$.totalPages").value(2));
    }

    @Test
    void getUsers_usesDefaults_whenNoParams() throws Exception {
        when(userService.getUsers(null, null, null, 0, 20))
                .thenReturn(new PageResponseDto<>(List.of(), 0, 20, 0, 0));

        mockMvc.perform(get(USERS_URL).with(admin()))
                .andExpect(status().isOk());

        verify(userService).getUsers(isNull(), isNull(), isNull(), eq(0), eq(20));
    }

    @Test
    void getUsers_returnsForbidden_forNonAdmin() throws Exception {
        mockMvc.perform(get(USERS_URL).with(jwt().authorities(new SimpleGrantedAuthority("ROLE_USER"))))
                .andExpect(status().isForbidden());

        verify(userService, never()).getUsers(any(), any(), any(), anyInt(), anyInt());
    }

    @Test
    void getUsers_returnsUnauthorized_withoutToken() throws Exception {
        mockMvc.perform(get(USERS_URL))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void getUsers_returnsBadRequest_whenSizeTooLarge() throws Exception {
        mockMvc.perform(get(USERS_URL).param("size", "101").with(admin()))
                .andExpect(status().isBadRequest());

        verify(userService, never()).getUsers(any(), any(), any(), anyInt(), anyInt());
    }

    @Test
    void getUsers_returnsBadRequest_whenPageNegative() throws Exception {
        mockMvc.perform(get(USERS_URL).param("page", "-1").with(admin()))
                .andExpect(status().isBadRequest());
    }

    @Test
    void getUsers_returnsBadRequest_whenStatusUnknown() throws Exception {
        mockMvc.perform(get(USERS_URL).param("status", "BANNED").with(admin()))
                .andExpect(status().isBadRequest());
    }

    @Test
    void getUserById_returnsUser_forAdmin() throws Exception {
        var id = UUID.randomUUID();
        when(userService.getUserById(id))
                .thenReturn(new UserResponseDto(id.toString(), "Jane", "Doe", "jane.doe@gmail.com", List.of("USER"), null, UserStatus.ACTIVE, false));

        mockMvc.perform(get(USERS_URL + "/" + id).with(admin()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userId").value(id.toString()))
                .andExpect(jsonPath("$.email").value("jane.doe@gmail.com"));
    }

    @Test
    void getUserById_returnsNotFound_whenMissing() throws Exception {
        var id = UUID.randomUUID();
        when(userService.getUserById(id)).thenThrow(new UserNotFoundException());

        mockMvc.perform(get(USERS_URL + "/" + id).with(admin()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.title").value("User Not Found"));
    }

    @Test
    void getUserById_returnsForbidden_forNonAdmin() throws Exception {
        mockMvc.perform(get(USERS_URL + "/" + UUID.randomUUID())
                        .with(jwt().authorities(new SimpleGrantedAuthority("ROLE_USER"))))
                .andExpect(status().isForbidden());

        verify(userService, never()).getUserById(any());
    }

    @Test
    void getUserById_returnsBadRequest_whenIdIsNotUuid() throws Exception {
        mockMvc.perform(get(USERS_URL + "/not-a-uuid").with(admin()))
                .andExpect(status().isBadRequest());
    }

    @Test
    void me_isAllowed_forNonAdmin() throws Exception {
        var id = UUID.randomUUID();
        when(userService.getCurrentUser(id))
                .thenReturn(new UserResponseDto(id.toString(), "Jane", "Doe", "jane.doe@gmail.com", List.of("USER"), null, UserStatus.ACTIVE, false));

        mockMvc.perform(get(USERS_URL + "/me")
                        .with(user(id)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userId").value(id.toString()));
    }

    @Test
    void me_returnsForbidden_forServiceToken() throws Exception {
        mockMvc.perform(get(USERS_URL + "/me").with(service("users:read")))
                .andExpect(status().isForbidden());

        verify(userService, never()).getCurrentUser(any());
    }

    @Test
    void getUsers_returnsForbidden_forServiceToken() throws Exception {
        mockMvc.perform(get(USERS_URL).with(service("users:read")))
                .andExpect(status().isForbidden());

        verify(userService, never()).getUsers(any(), any(), any(), anyInt(), anyInt());
    }

    @Test
    void updateStatus_returnsNoContent_forAdmin() throws Exception {
        var id = UUID.randomUUID();

        mockMvc.perform(patch(USERS_URL + "/" + id + "/status")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\": \"SUSPENDED\"}")
                        .with(admin()))
                .andExpect(status().isNoContent());

        verify(userService).updateUserStatus(ADMIN_ID, id, UserStatus.SUSPENDED);
    }

    @Test
    void updateStatus_returnsForbidden_forNonAdmin() throws Exception {
        mockMvc.perform(patch(USERS_URL + "/" + UUID.randomUUID() + "/status")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\": \"SUSPENDED\"}")
                        .with(jwt().authorities(new SimpleGrantedAuthority("ROLE_USER"))))
                .andExpect(status().isForbidden());

        verify(userService, never()).updateUserStatus(any(), any(), any());
    }

    @Test
    void updateStatus_returnsBadRequest_whenStatusMissing() throws Exception {
        mockMvc.perform(patch(USERS_URL + "/" + UUID.randomUUID() + "/status")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}")
                        .with(admin()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.status[0]").value("Status is required"));
    }

    @Test
    void updateStatus_returnsNotFound_whenUserMissing() throws Exception {
        var id = UUID.randomUUID();
        doThrow(new UserNotFoundException()).when(userService).updateUserStatus(ADMIN_ID, id, UserStatus.ACTIVE);

        mockMvc.perform(patch(USERS_URL + "/" + id + "/status")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\": \"ACTIVE\"}")
                        .with(admin()))
                .andExpect(status().isNotFound());
    }

    @Test
    void updateStatus_returnsConflict_whenAdminChangesOwnStatus() throws Exception {
        doThrow(new OwnStatusChangeException()).when(userService)
                .updateUserStatus(ADMIN_ID, ADMIN_ID, UserStatus.SUSPENDED);

        mockMvc.perform(patch(USERS_URL + "/" + ADMIN_ID + "/status")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\": \"SUSPENDED\"}")
                        .with(admin()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("You cannot change your own account status"));
    }

    @Test
    void updateMe_returnsUpdatedUser() throws Exception {
        var id = UUID.randomUUID();
        var request = new UpdateUserRequestDto("Janet", null, "+254707127309");
        when(userService.updateCurrentUser(id, request))
                .thenReturn(new UserResponseDto(id.toString(), "Janet", "Doe", "jane.doe@gmail.com", List.of("USER"), null, UserStatus.ACTIVE, false));

        mockMvc.perform(patch(USERS_URL + "/me")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"firstName\": \"Janet\", \"phoneNumber\": \"+254707127309\"}")
                        .with(user(id)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.firstName").value("Janet"));
    }

    @Test
    void updateMe_returnsBadRequest_whenFieldsInvalid() throws Exception {
        mockMvc.perform(patch(USERS_URL + "/me")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"firstName\": \"  \", \"phoneNumber\": \"12ab\"}")
                        .with(user(UUID.randomUUID())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.firstName").exists())
                .andExpect(jsonPath("$.errors.phoneNumber").exists());

        verify(userService, never()).updateCurrentUser(any(), any());
    }

    @Test
    void changeEmail_returnsAccepted_andRequestsConfirmation() throws Exception {
        var id = UUID.randomUUID();

        mockMvc.perform(post(USERS_URL + "/me/email")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"newEmail\": \"janet@gmail.com\"}")
                        .with(user(id)))
                .andExpect(status().isAccepted());

        verify(userService).requestEmailChange(id, "janet@gmail.com");
    }

    @Test
    void requestEmailVerification_returnsAccepted() throws Exception {
        var id = UUID.randomUUID();

        mockMvc.perform(post(USERS_URL + "/me/email/verification").with(user(id)))
                .andExpect(status().isAccepted());

        verify(userService).requestEmailVerification(id);
    }

    @Test
    void requestEmailVerification_returnsUnauthorized_withoutToken() throws Exception {
        mockMvc.perform(post(USERS_URL + "/me/email/verification"))
                .andExpect(status().isUnauthorized());

        verify(userService, never()).requestEmailVerification(any());
    }

    @Test
    void changeEmail_returnsBadRequest_whenEmailInvalid() throws Exception {
        mockMvc.perform(post(USERS_URL + "/me/email")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"newEmail\": \"not-an-email\"}")
                        .with(user(UUID.randomUUID())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.newEmail").exists());

        verify(userService, never()).requestEmailChange(any(), any());
    }

    @Test
    void changeEmail_returnsConflict_whenEmailTaken() throws Exception {
        doThrow(new EmailAlreadyExistsException()).when(userService).requestEmailChange(any(), any());

        mockMvc.perform(post(USERS_URL + "/me/email")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"newEmail\": \"taken@gmail.com\"}")
                        .with(user(UUID.randomUUID())))
                .andExpect(status().isConflict());
    }

    @Test
    void changeEmail_returnsUnauthorized_withoutToken() throws Exception {
        mockMvc.perform(post(USERS_URL + "/me/email")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"newEmail\": \"janet@gmail.com\"}"))
                .andExpect(status().isUnauthorized());

        verify(userService, never()).requestEmailChange(any(), any());
    }

    @Test
    void confirmEmailChange_isPublic_andReturnsNoContent() throws Exception {
        mockMvc.perform(post(USERS_URL + "/me/email/confirm")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\": \"raw-token\"}"))
                .andExpect(status().isNoContent());

        verify(userService).confirmEmailChange("raw-token");
    }

    @Test
    void confirmEmailChange_returnsBadRequest_whenTokenInvalid() throws Exception {
        doThrow(new InvalidAccountActionTokenException()).when(userService).confirmEmailChange("bad-token");

        mockMvc.perform(post(USERS_URL + "/me/email/confirm")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\": \"bad-token\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("This link is invalid or has expired"));
    }

    @Test
    void updateMe_returnsConflict_whenPhoneNumberTaken() throws Exception {
        when(userService.updateCurrentUser(any(), any()))
                .thenThrow(new PhoneNumberAlreadyExistsException());

        mockMvc.perform(patch(USERS_URL + "/me")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"phoneNumber\": \"+254707127309\"}")
                        .with(user(UUID.randomUUID())))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("Phone number already exists"))
                .andExpect(jsonPath("$.detail").value("An account with this phone number already exists"));
    }

    @Test
    void updateMe_returnsUnauthorized_withoutToken() throws Exception {
        mockMvc.perform(patch(USERS_URL + "/me")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"firstName\": \"Janet\"}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void updateRoles_returnsUpdatedUser_forAdmin() throws Exception {
        var id = UUID.randomUUID();
        when(userService.updateUserRoles(ADMIN_ID, id, Set.of(Role.USER, Role.ADMIN)))
                .thenReturn(new UserResponseDto(id.toString(), "Jane", "Doe", "jane.doe@gmail.com", List.of("ADMIN", "USER"), null, UserStatus.ACTIVE, false));

        mockMvc.perform(put(USERS_URL + "/" + id + "/roles")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"roles\": [\"USER\", \"ADMIN\"]}")
                        .with(admin()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.roles", containsInAnyOrder("ADMIN", "USER")));
    }

    @Test
    void updateRoles_returnsForbidden_forNonAdmin() throws Exception {
        mockMvc.perform(put(USERS_URL + "/" + UUID.randomUUID() + "/roles")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"roles\": [\"ADMIN\"]}")
                        .with(user(UUID.randomUUID())))
                .andExpect(status().isForbidden());

        verify(userService, never()).updateUserRoles(any(), any(), any());
    }

    @Test
    void updateRoles_returnsUnauthorized_withoutToken() throws Exception {
        mockMvc.perform(put(USERS_URL + "/" + UUID.randomUUID() + "/roles")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"roles\": [\"ADMIN\"]}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void updateRoles_returnsBadRequest_whenRolesEmpty() throws Exception {
        mockMvc.perform(put(USERS_URL + "/" + UUID.randomUUID() + "/roles")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"roles\": []}")
                        .with(admin()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.roles").exists());

        verify(userService, never()).updateUserRoles(any(), any(), any());
    }

    @Test
    void updateRoles_returnsBadRequest_whenRoleUnknown() throws Exception {
        mockMvc.perform(put(USERS_URL + "/" + UUID.randomUUID() + "/roles")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"roles\": [\"SUPERUSER\"]}")
                        .with(admin()))
                .andExpect(status().isBadRequest());

        verify(userService, never()).updateUserRoles(any(), any(), any());
    }

    @Test
    void updateRoles_returnsNotFound_whenUserMissing() throws Exception {
        var id = UUID.randomUUID();
        when(userService.updateUserRoles(ADMIN_ID, id, Set.of(Role.ADMIN))).thenThrow(new UserNotFoundException());

        mockMvc.perform(put(USERS_URL + "/" + id + "/roles")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"roles\": [\"ADMIN\"]}")
                        .with(admin()))
                .andExpect(status().isNotFound());
    }

    @Test
    void updateRoles_returnsConflict_whenAdminChangesOwnRoles() throws Exception {
        when(userService.updateUserRoles(ADMIN_ID, ADMIN_ID, Set.of(Role.USER))).thenThrow(new OwnRoleChangeException());

        mockMvc.perform(put(USERS_URL + "/" + ADMIN_ID + "/roles")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"roles\": [\"USER\"]}")
                        .with(admin()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("You cannot change your own roles"));
    }

    @Test
    void deleteMe_returnsAccepted_andRequestsConfirmationEmail() throws Exception {
        var id = UUID.randomUUID();

        mockMvc.perform(delete(USERS_URL + "/me").with(user(id)))
                .andExpect(status().isAccepted())
                .andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE));

        verify(userService).requestAccountDeletion(id);
    }

    @Test
    void deleteMe_returnsUnauthorized_withoutToken() throws Exception {
        mockMvc.perform(delete(USERS_URL + "/me"))
                .andExpect(status().isUnauthorized());

        verify(userService, never()).requestAccountDeletion(any());
    }

    @Test
    void confirmDeleteMe_isPublic_returnsNoContentAndClearsAuthCookies() throws Exception {
        mockMvc.perform(post(USERS_URL + "/me/delete/confirm")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\": \"raw-token\"}"))
                .andExpect(status().isNoContent())
                .andExpect(header().stringValues(HttpHeaders.SET_COOKIE, hasItems(
                        allOf(startsWith("access_token="), containsString("Max-Age=0")),
                        allOf(startsWith("refresh_token="), containsString("Max-Age=0")))));

        verify(userService).confirmAccountDeletion("raw-token");
    }

    @Test
    void confirmDeleteMe_returnsBadRequest_whenTokenInvalid() throws Exception {
        doThrow(new InvalidAccountActionTokenException()).when(userService).confirmAccountDeletion("bad-token");

        mockMvc.perform(post(USERS_URL + "/me/delete/confirm")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\": \"bad-token\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("This link is invalid or has expired"))
                .andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE));
    }

    @Test
    void confirmDeleteMe_returnsBadRequest_whenTokenMissing() throws Exception {
        mockMvc.perform(post(USERS_URL + "/me/delete/confirm")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.token").exists());

        verify(userService, never()).confirmAccountDeletion(any());
    }

    @Test
    void updateStatus_returnsBadRequest_whenStatusIsDeleted() throws Exception {
        var id = UUID.randomUUID();
        doThrow(new InvalidStatusChangeException("Accounts can only be deleted by their owner"))
                .when(userService).updateUserStatus(ADMIN_ID, id, UserStatus.DELETED);

        mockMvc.perform(patch(USERS_URL + "/" + id + "/status")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\": \"DELETED\"}")
                        .with(admin()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Accounts can only be deleted by their owner"));
    }

    @Test
    void updateStatus_returnsConflict_whenUserIsDeleted() throws Exception {
        var id = UUID.randomUUID();
        doThrow(new UserDeletedException()).when(userService).updateUserStatus(ADMIN_ID, id, UserStatus.ACTIVE);

        mockMvc.perform(patch(USERS_URL + "/" + id + "/status")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\": \"ACTIVE\"}")
                        .with(admin()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("Account deleted"));
    }

    @Test
    void changePassword_returnsNoContentAndClearsAuthCookies() throws Exception {
        var id = UUID.randomUUID();

        mockMvc.perform(patch(USERS_URL + "/me/password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"currentPassword\": \"OldPassw0rd!\", \"newPassword\": \"NewPassw0rd!\"}")
                        .with(user(id)))
                .andExpect(status().isNoContent())
                .andExpect(header().stringValues(HttpHeaders.SET_COOKIE, hasItems(
                        allOf(startsWith("access_token="), containsString("Max-Age=0")),
                        allOf(startsWith("refresh_token="), containsString("Max-Age=0")))));

        verify(userService).changePassword(id, new ChangePasswordRequestDto("OldPassw0rd!", "NewPassw0rd!"));
    }

    @Test
    void changePassword_returnsBadRequest_whenCurrentPasswordWrong() throws Exception {
        doThrow(new InvalidCurrentPasswordException("Current password is incorrect"))
                .when(userService).changePassword(any(), any());

        mockMvc.perform(patch(USERS_URL + "/me/password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"currentPassword\": \"wrong\", \"newPassword\": \"NewPassw0rd!\"}")
                        .with(user(UUID.randomUUID())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Current password is incorrect"))
                .andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE));
    }

    @Test
    void changePassword_returnsBadRequest_whenFieldsInvalid() throws Exception {
        mockMvc.perform(patch(USERS_URL + "/me/password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"currentPassword\": \"\", \"newPassword\": \"short\"}")
                        .with(user(UUID.randomUUID())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.currentPassword").exists())
                .andExpect(jsonPath("$.errors.newPassword").exists());

        verify(userService, never()).changePassword(any(), any());
    }

    @Test
    void changePassword_returnsUnauthorized_withoutToken() throws Exception {
        mockMvc.perform(patch(USERS_URL + "/me/password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"currentPassword\": \"OldPassw0rd!\", \"newPassword\": \"NewPassw0rd!\"}"))
                .andExpect(status().isUnauthorized());

        verify(userService, never()).changePassword(any(), any());
    }

    private static RequestPostProcessor user(UUID id) {
        return jwt().jwt(j -> j.subject(id.toString()).claim("roles", List.of("USER")))
                .authorities(new SimpleGrantedAuthority("ROLE_USER"));
    }

    private static RequestPostProcessor admin() {
        return jwt().jwt(j -> j.subject(ADMIN_ID.toString()).claim("roles", List.of("ADMIN")))
                .authorities(new SimpleGrantedAuthority("ROLE_ADMIN"));
    }

    private static RequestPostProcessor service(String scope) {
        return jwt().jwt(j -> j.subject("dispatch-service").claim("client_id", "dispatch-service").claim("scope", scope))
                .authorities(new SimpleGrantedAuthority("SCOPE_" + scope));
    }
}
