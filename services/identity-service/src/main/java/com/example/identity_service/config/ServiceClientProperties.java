package com.example.identity_service.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;
import java.util.Map;
import java.util.Set;

@ConfigurationProperties(prefix = "security.service-clients")
public record ServiceClientProperties(
        @DefaultValue("5m") Duration tokenTtl,
        Map<String, Client> clients
) {

    public ServiceClientProperties {
        clients = clients == null ? Map.of() : Map.copyOf(clients);
    }

    public record Client(String secretHash, Set<String> scopes) {

        public Client {
            scopes = scopes == null ? Set.of() : Set.copyOf(scopes);
        }
    }
}
