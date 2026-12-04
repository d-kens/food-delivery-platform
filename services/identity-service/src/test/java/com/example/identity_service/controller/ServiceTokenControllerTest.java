package com.example.identity_service.controller;

import com.example.identity_service.config.SecurityConfig;
import com.example.identity_service.exception.ServiceTokenException;
import com.example.identity_service.security.GoogleLoginFailureHandler;
import com.example.identity_service.security.GoogleLoginSuccessHandler;
import com.example.identity_service.service.ServiceToken;
import com.example.identity_service.service.ServiceTokenService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.Set;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(ServiceTokenController.class)
@Import(SecurityConfig.class)
class ServiceTokenControllerTest {

    private static final String URL = "/auth/service-token";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private ServiceTokenService serviceTokenService;

    @MockitoBean
    private JwtDecoder jwtDecoder;

    @MockitoBean
    private GoogleLoginSuccessHandler googleLoginSuccessHandler;

    @MockitoBean
    private GoogleLoginFailureHandler googleLoginFailureHandler;

    @Test
    void issue_returnsToken_withoutBearerToken() throws Exception {
        when(serviceTokenService.issue("dispatch-service", "s3cret:x", "client_credentials", "users:read"))
                .thenReturn(new ServiceToken("signed-jwt", Duration.ofMinutes(5), Set.of("users:read")));

        mockMvc.perform(post(URL)
                        .header(HttpHeaders.AUTHORIZATION, basic("dispatch-service", "s3cret:x"))
                        .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .param("grant_type", "client_credentials")
                        .param("scope", "users:read"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.access_token").value("signed-jwt"))
                .andExpect(jsonPath("$.token_type").value("Bearer"))
                .andExpect(jsonPath("$.expires_in").value(300))
                .andExpect(jsonPath("$.scope").value("users:read"));
    }

    @Test
    void issue_decodesUrlEncodedCredentials() throws Exception {
        when(serviceTokenService.issue("dispatch-service", "a+b c", "client_credentials", null))
                .thenReturn(new ServiceToken("signed-jwt", Duration.ofMinutes(5), Set.of("users:read")));

        mockMvc.perform(post(URL)
                        .header(HttpHeaders.AUTHORIZATION, basic("dispatch-service", "a%2Bb+c"))
                        .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .param("grant_type", "client_credentials"))
                .andExpect(status().isOk());
    }

    @Test
    void issue_returnsInvalidClient_withoutAuthorizationHeader() throws Exception {
        mockMvc.perform(post(URL)
                        .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .param("grant_type", "client_credentials"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, "Basic realm=\"identity-service\""))
                .andExpect(jsonPath("$.error").value("invalid_client"));

        verifyNoInteractions(serviceTokenService);
    }

    @Test
    void issue_returnsInvalidClient_forMalformedBasicHeader() throws Exception {
        mockMvc.perform(post(URL)
                        .header(HttpHeaders.AUTHORIZATION, "Basic not-base64!")
                        .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .param("grant_type", "client_credentials"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error").value("invalid_client"));

        verify(serviceTokenService, never()).issue(any(), any(), any(), any());
    }

    @Test
    void issue_returnsInvalidClient_whenServiceRejectsCredentials() throws Exception {
        when(serviceTokenService.issue("dispatch-service", "wrong", "client_credentials", null))
                .thenThrow(ServiceTokenException.invalidClient());

        mockMvc.perform(post(URL)
                        .header(HttpHeaders.AUTHORIZATION, basic("dispatch-service", "wrong"))
                        .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .param("grant_type", "client_credentials"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().exists(HttpHeaders.WWW_AUTHENTICATE))
                .andExpect(jsonPath("$.error").value("invalid_client"));
    }

    @Test
    void issue_returnsBadRequest_forInvalidScope() throws Exception {
        when(serviceTokenService.issue("dispatch-service", "s3cret", "client_credentials", "orders:write"))
                .thenThrow(ServiceTokenException.invalidScope());

        mockMvc.perform(post(URL)
                        .header(HttpHeaders.AUTHORIZATION, basic("dispatch-service", "s3cret"))
                        .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .param("grant_type", "client_credentials")
                        .param("scope", "orders:write"))
                .andExpect(status().isBadRequest())
                .andExpect(header().doesNotExist(HttpHeaders.WWW_AUTHENTICATE))
                .andExpect(jsonPath("$.error").value("invalid_scope"));
    }

    private static String basic(String clientId, String secret) {
        String raw = clientId + ":" + secret;
        return "Basic " + Base64.getEncoder().encodeToString(raw.getBytes(StandardCharsets.UTF_8));
    }
}
