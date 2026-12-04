package com.example.identity_service.service;

import com.example.identity_service.config.ServiceClientProperties;
import com.example.identity_service.exception.ServiceTokenException;
import com.example.identity_service.security.JwtService;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.util.Arrays;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

@Service
public class ServiceTokenService {

    public static final String CLIENT_CREDENTIALS = "client_credentials";

    private final ServiceClientProperties properties;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final String unknownClientHash;

    public ServiceTokenService(ServiceClientProperties properties, PasswordEncoder passwordEncoder, JwtService jwtService) {
        this.properties = properties;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.unknownClientHash = passwordEncoder.encode("unknown-client");
    }

    public ServiceToken issue(String clientId, String clientSecret, String grantType, String scope) {
        ServiceClientProperties.Client client = authenticate(clientId, clientSecret);

        if (grantType == null || grantType.isBlank()) {
            throw ServiceTokenException.invalidRequest("grant_type is required");
        }
        if (!CLIENT_CREDENTIALS.equals(grantType)) {
            throw ServiceTokenException.unsupportedGrantType();
        }

        Set<String> scopes = grantedScopes(client, scope);
        String token = jwtService.generateServiceToken(clientId, scopes, properties.tokenTtl());
        return new ServiceToken(token, properties.tokenTtl(), scopes);
    }

    private ServiceClientProperties.Client authenticate(String clientId, String clientSecret) {
        ServiceClientProperties.Client client = properties.clients().get(clientId);
        String hash = client == null || client.secretHash() == null ? unknownClientHash : client.secretHash();
        boolean matches = passwordEncoder.matches(clientSecret, hash);
        if (client == null || client.secretHash() == null || !matches) {
            throw ServiceTokenException.invalidClient();
        }
        return client;
    }

    private static Set<String> grantedScopes(ServiceClientProperties.Client client, String scope) {
        Set<String> requested = scope == null ? Set.of() : Arrays.stream(scope.trim().split("\\s+"))
                .filter(s -> !s.isEmpty())
                .collect(Collectors.toSet());
        Set<String> granted = new TreeSet<>(requested.isEmpty() ? client.scopes() : requested);
        if (granted.isEmpty() || !client.scopes().containsAll(granted)) {
            throw ServiceTokenException.invalidScope();
        }
        return granted;
    }
}
