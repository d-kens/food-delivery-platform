package com.example.identity_service.controller;

import com.example.identity_service.common.UserStatus;
import com.example.identity_service.dto.AuthRequestDto;
import com.example.identity_service.dto.UserResponseDto;
import com.example.identity_service.dto.RegistrationRequestDto;
import com.example.identity_service.exception.EmailAlreadyExistsException;
import com.example.identity_service.exception.InvalidCredentialException;
import com.example.identity_service.exception.InvalidRefreshTokenException;
import com.example.identity_service.exception.UserSuspendedException;
import com.example.identity_service.config.SecurityConfig;
import com.example.identity_service.security.GoogleLoginFailureHandler;
import com.example.identity_service.security.GoogleLoginSuccessHandler;
import com.example.identity_service.security.AuthCookieService;
import com.example.identity_service.exception.InvalidAccountActionTokenException;
import com.example.identity_service.service.AuthenticationService;
import com.example.identity_service.service.EmailVerificationService;
import com.example.identity_service.service.LoginResult;
import com.example.identity_service.service.RefreshResult;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseCookie;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.UUID;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.startsWith;
import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.hasItems;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(AuthenticationController.class)
@Import(SecurityConfig.class)
class AuthenticationControllerTest {

    private static final String LOGIN_URL = "/auth/login";
    private static final String REGISTER_URL = "/auth/register";
    private static final String REFRESH_TOKEN_URL = "/auth/refresh-token";
    private static final String LOGOUT_URL = "/auth/logout";
    private static final String VERIFY_EMAIL_URL = "/auth/verify-email";

    private static final String VALID_LOGIN_REQUEST = """
            {
              "email": "jane.doe@gmail.com",
              "password": "T3st@12367"
            }
            """;

    private static final String VALID_REQUEST = """
            {
              "email": "jane.doe@gmail.com",
              "password": "T3st@12367",
              "firstName": "Jane",
              "lastName": "Doe"
            }
            """;

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private AuthenticationService authenticationService;

    // Required by the resource server config in SecurityConfig; not loaded by @WebMvcTest.
    @MockitoBean
    private JwtDecoder jwtDecoder;

    @MockitoBean
    private GoogleLoginSuccessHandler googleLoginSuccessHandler;

    @MockitoBean
    private GoogleLoginFailureHandler googleLoginFailureHandler;

    @MockitoBean
    private AuthCookieService authCookieService;

    @MockitoBean
    private EmailVerificationService emailVerificationService;

    @BeforeEach
    void stubClearedCookies() {
        when(authCookieService.clearedCookies()).thenReturn(new String[] {
                "access_token=; Path=/; Max-Age=0", "refresh_token=; Path=/auth; Max-Age=0"});
    }

    @Test
    void register_returnsCreatedWithResponseBody() throws Exception {
        var id = UUID.randomUUID();
        when(authenticationService.register(any(RegistrationRequestDto.class))).thenReturn(new UserResponseDto(
                id.toString(),
                "Jane",
                "Doe",
                "jane.doe@gmail.com",
                List.of("USER"),
                null,
                UserStatus.ACTIVE, false));

        mockMvc.perform(post(REGISTER_URL)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_REQUEST))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.userId").value(id.toString()))
                .andExpect(jsonPath("$.email").value("jane.doe@gmail.com"))
                .andExpect(jsonPath("$.roles", contains("USER")))
                .andExpect(jsonPath("$.status").value("ACTIVE"));
    }

    @Test
    void register_returnsBadRequestWithFieldErrors_whenRequestIsInvalid() throws Exception {
        var invalidRequest = """
                {
                  "email": "not-an-email",
                  "password": "short",
                  "firstName": "",
                  "lastName": "Doe"
                }
                """;

        mockMvc.perform(post(REGISTER_URL)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(invalidRequest))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Validation failed"))
                .andExpect(jsonPath("$.errors.email").exists())
                .andExpect(jsonPath("$.errors.password").exists())
                .andExpect(jsonPath("$.errors.firstName").exists())
                .andExpect(jsonPath("$.errors.lastName").doesNotExist());

        verify(authenticationService, never()).register(any());
    }

    @Test
    void register_returnsConflict_whenEmailAlreadyExists() throws Exception {
        when(authenticationService.register(any(RegistrationRequestDto.class)))
                .thenThrow(new EmailAlreadyExistsException());

        mockMvc.perform(post(REGISTER_URL)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_REQUEST))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("Email already exists"))
                .andExpect(jsonPath("$.detail").value("An account with this email already exists"));
    }

    @Test
    void register_returnsInternalServerError_whenUnexpectedErrorOccurs() throws Exception {
        when(authenticationService.register(any(RegistrationRequestDto.class)))
                .thenThrow(new IllegalStateException("database is down"));

        mockMvc.perform(post(REGISTER_URL)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_REQUEST))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.detail").value("An unexpected error occurred"));
    }

    @Test
    void login_returnsOkWithLoginResponse() throws Exception {
        var userId = UUID.randomUUID().toString();

        when(authenticationService.login(any(AuthRequestDto.class))).thenReturn(
                new LoginResult(
                        new UserResponseDto(
                                userId,
                                "Jane",
                                "Doe",
                                "jane.doe@gmail.com",
                                List.of("USER")
                        , null, UserStatus.ACTIVE, false),
                        "access-token",
                        "refresh-token"
                )
        );
        when(authCookieService.accessTokenCookie("access-token")).thenReturn(
                ResponseCookie.from(AuthCookieService.ACCESS_TOKEN_COOKIE, "access-token")
                        .path("/")
                        .httpOnly(true)
                        .build()
        );
        when(authCookieService.refreshTokenCookie("refresh-token")).thenReturn(
                ResponseCookie.from(AuthCookieService.REFRESH_TOKEN_COOKIE, "refresh-token")
                        .path("/auth")
                        .httpOnly(true)
                        .build()
        );

        mockMvc.perform(post(LOGIN_URL)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_LOGIN_REQUEST))
                .andExpect(status().isOk())
                .andExpect(header().stringValues(HttpHeaders.SET_COOKIE, hasItems(
                        containsString("access_token=access-token"),
                        containsString("refresh_token=refresh-token"))))
                .andExpect(jsonPath("$.refreshToken").doesNotExist())
                .andExpect(jsonPath("$.accessToken").doesNotExist())
                .andExpect(jsonPath("$.userId").value(userId))
                .andExpect(jsonPath("$.email").value("jane.doe@gmail.com"))
                .andExpect(jsonPath("$.roles", contains("USER")));
    }

    @Test
    void login_returnsBadRequestWithFieldErrors_whenRequestIsInvalid() throws Exception {
        var invalidRequest = """
                {
                  "email": "not-an-email",
                  "password": ""
                }
                """;

        mockMvc.perform(post(LOGIN_URL)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(invalidRequest))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Validation failed"))
                .andExpect(jsonPath("$.errors.email").exists())
                .andExpect(jsonPath("$.errors.password").exists());

        verify(authenticationService, never()).login(any());
    }

    @Test
    void login_returnsUnauthorized_whenCredentialsAreInvalid() throws Exception {
        when(authenticationService.login(any(AuthRequestDto.class)))
                .thenThrow(new InvalidCredentialException());

        mockMvc.perform(post(LOGIN_URL)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_LOGIN_REQUEST))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.title").value("Invalid Credentials"))
                .andExpect(jsonPath("$.detail").value("Invalid email or password"));
    }

    @Test
    void login_returnsForbidden_whenUserIsSuspended() throws Exception {
        when(authenticationService.login(any(AuthRequestDto.class)))
                .thenThrow(new UserSuspendedException());

        mockMvc.perform(post(LOGIN_URL)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_LOGIN_REQUEST))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.title").value("Account Suspended"))
                .andExpect(jsonPath("$.detail").value("Your account has been suspended"));
    }

    @Test
    void refreshToken_returnsOkWithAuthenticationResponse() throws Exception {
        var userId = UUID.randomUUID().toString();
        String refreshToken = "valid-refresh-token";
        var authResponse = new UserResponseDto(
                userId,
                "Jane",
                "Doe",
                "jane.doe@gmail.com",
                List.of("USER")
        , null, UserStatus.ACTIVE, false);

        when(authenticationService.refreshToken(refreshToken)).thenReturn(new RefreshResult(authResponse, "access-token"));
        when(authCookieService.accessTokenCookie("access-token")).thenReturn(
                ResponseCookie.from(AuthCookieService.ACCESS_TOKEN_COOKIE, "access-token").path("/").httpOnly(true).build()
        );

        mockMvc.perform(post(REFRESH_TOKEN_URL)
                    .cookie(new Cookie(AuthCookieService.REFRESH_TOKEN_COOKIE, refreshToken)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").doesNotExist())
                .andExpect(jsonPath("$.userId").value(userId))
                .andExpect(jsonPath("$.email").value("jane.doe@gmail.com"))
                .andExpect(jsonPath("$.roles", contains("USER")))
                .andExpect(header().stringValues(HttpHeaders.SET_COOKIE, hasItems(containsString("access_token=access-token"))))
                .andExpect(jsonPath("$.refreshToken").doesNotExist());
    }

    @Test
    void refreshToken_returnsUnauthorized_whenCookieIsMissing() throws Exception {
        when(authenticationService.refreshToken(null))
                .thenThrow(new InvalidRefreshTokenException());

        mockMvc.perform(post(REFRESH_TOKEN_URL))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.title").value("Invalid Refresh Token"))
                .andExpect(jsonPath("$.detail").value("Invalid or expired refresh token"));

        verify(authenticationService).refreshToken(null);
    }

    @Test
    void refreshToken_returnsUnauthorized_whenTokenIsInvalid() throws Exception {
        String refreshToken = "invalid-refresh-token";
        when(authenticationService.refreshToken(refreshToken))
                .thenThrow(new InvalidRefreshTokenException());

        mockMvc.perform(post(REFRESH_TOKEN_URL)
                    .cookie(new Cookie(AuthCookieService.REFRESH_TOKEN_COOKIE, refreshToken)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.title").value("Invalid Refresh Token"))
                .andExpect(jsonPath("$.detail").value("Invalid or expired refresh token"));

        verify(authenticationService).refreshToken(refreshToken);
    }

    @Test
    void refreshToken_returnsForbidden_whenUserIsSuspended() throws Exception {
        String refreshToken = "valid-refresh-token";
        when(authenticationService.refreshToken(refreshToken))
                .thenThrow(new UserSuspendedException());

        mockMvc.perform(post(REFRESH_TOKEN_URL)
                        .cookie(new Cookie(AuthCookieService.REFRESH_TOKEN_COOKIE, refreshToken)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.title").value("Account Suspended"))
                .andExpect(jsonPath("$.detail").value("Your account has been suspended"));

        verify(authenticationService).refreshToken(refreshToken);
    }

    @Test
    void refreshToken_clearsBothCookies_whenRefreshTokenIsInvalid() throws Exception {
        when(authenticationService.refreshToken("dead-token")).thenThrow(new InvalidRefreshTokenException());

        mockMvc.perform(post(REFRESH_TOKEN_URL)
                        .cookie(new Cookie(AuthCookieService.REFRESH_TOKEN_COOKIE, "dead-token")))
                .andExpect(status().isUnauthorized())
                .andExpect(header().stringValues(HttpHeaders.SET_COOKIE, hasItems(
                        allOf(startsWith("access_token=;"), containsString("Max-Age=0")),
                        allOf(startsWith("refresh_token=;"), containsString("Max-Age=0")))));
    }

    @Test
    void logout_succeeds_withoutRefreshCookie() throws Exception {
        mockMvc.perform(post(LOGOUT_URL))
                .andExpect(status().isNoContent());

        verify(authenticationService).logout(null);
    }

    @Test
    void verifyEmail_isPublic_andReturnsNoContent() throws Exception {
        mockMvc.perform(post(VERIFY_EMAIL_URL)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\": \"raw-token\"}"))
                .andExpect(status().isNoContent());

        verify(emailVerificationService).verify("raw-token");
    }

    @Test
    void verifyEmail_returnsBadRequest_whenTokenInvalid() throws Exception {
        doThrow(new InvalidAccountActionTokenException()).when(emailVerificationService).verify("bad-token");

        mockMvc.perform(post(VERIFY_EMAIL_URL)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\": \"bad-token\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("This link is invalid or has expired"));
    }

    @Test
    void verifyEmail_returnsBadRequest_whenTokenMissing() throws Exception {
        mockMvc.perform(post(VERIFY_EMAIL_URL)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest());

        verify(emailVerificationService, never()).verify(any());
    }
}
