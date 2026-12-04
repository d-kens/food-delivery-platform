package com.example.identity_service.service;

import com.example.identity_service.config.ServiceClientProperties;
import com.example.identity_service.exception.ServiceTokenException;
import com.example.identity_service.security.JwtService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Duration;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ServiceTokenServiceTest {

    private static final String CLIENT_ID = "dispatch-service";
    private static final String SECRET = "dispatch-secret";
    private static final Duration TTL = Duration.ofMinutes(5);

    private final PasswordEncoder passwordEncoder = new BCryptPasswordEncoder(4);
    private final JwtService jwtService = mock(JwtService.class);
    private ServiceTokenService service;

    @BeforeEach
    void setUp() {
        var client = new ServiceClientProperties.Client(passwordEncoder.encode(SECRET), Set.of("users:read", "users:roles:write"));
        var properties = new ServiceClientProperties(TTL, Map.of(CLIENT_ID, client));
        service = new ServiceTokenService(properties, passwordEncoder, jwtService);
        when(jwtService.generateServiceToken(any(), any(), any())).thenReturn("signed-jwt");
    }

    @Test
    void issue_grantsAllAllowedScopes_whenNoScopeRequested() {
        var token = service.issue(CLIENT_ID, SECRET, "client_credentials", null);

        assertThat(token.value()).isEqualTo("signed-jwt");
        assertThat(token.ttl()).isEqualTo(TTL);
        assertThat(token.scopes()).containsExactly("users:read", "users:roles:write");
        verify(jwtService).generateServiceToken(CLIENT_ID, Set.of("users:read", "users:roles:write"), TTL);
    }

    @Test
    void issue_grantsOnlyRequestedScopes() {
        var token = service.issue(CLIENT_ID, SECRET, "client_credentials", "  users:read  ");

        assertThat(token.scopes()).containsExactly("users:read");
    }

    @Test
    void issue_rejectsScopeNotAllowedForClient() {
        assertError(() -> service.issue(CLIENT_ID, SECRET, "client_credentials", "users:read orders:write"), "invalid_scope");
    }

    @Test
    void issue_rejectsWrongSecret() {
        assertError(() -> service.issue(CLIENT_ID, "wrong", "client_credentials", null), "invalid_client");
    }

    @Test
    void issue_rejectsUnknownClient() {
        assertError(() -> service.issue("unknown-service", SECRET, "client_credentials", null), "invalid_client");
    }

    @Test
    void issue_rejectsUnsupportedGrantType() {
        assertError(() -> service.issue(CLIENT_ID, SECRET, "password", null), "unsupported_grant_type");
    }

    @Test
    void issue_rejectsMissingGrantType() {
        assertError(() -> service.issue(CLIENT_ID, SECRET, null, null), "invalid_request");
    }

    @Test
    void issue_checksClientBeforeGrantType() {
        assertError(() -> service.issue(CLIENT_ID, "wrong", "password", null), "invalid_client");
    }

    @Test
    void issue_rejectsClientWithNoScopes() {
        var properties = new ServiceClientProperties(TTL, Map.of(CLIENT_ID,
                new ServiceClientProperties.Client(passwordEncoder.encode(SECRET), null)));
        var noScopes = new ServiceTokenService(properties, passwordEncoder, jwtService);

        assertError(() -> noScopes.issue(CLIENT_ID, SECRET, "client_credentials", null), "invalid_scope");
    }

    private void assertError(Runnable call, String error) {
        assertThatThrownBy(call::run)
                .isInstanceOf(ServiceTokenException.class)
                .extracting("error").isEqualTo(error);
        verify(jwtService, never()).generateServiceToken(anyString(), any(), any());
    }
}
