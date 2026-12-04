package com.example.identity_service.controller;

import com.example.identity_service.dto.ServiceTokenResponseDto;
import com.example.identity_service.exception.ServiceTokenException;
import com.example.identity_service.service.ServiceToken;
import com.example.identity_service.service.ServiceTokenService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Map;

@RestController
@RequiredArgsConstructor
public class ServiceTokenController {

    private static final String BASIC_PREFIX = "Basic ";

    private final ServiceTokenService serviceTokenService;

    @PostMapping(path = "/auth/service-token", consumes = MediaType.APPLICATION_FORM_URLENCODED_VALUE)
    public ResponseEntity<ServiceTokenResponseDto> issue(
            @RequestHeader(name = HttpHeaders.AUTHORIZATION, required = false) final String authorization,
            @RequestParam(name = "grant_type", required = false) final String grantType,
            @RequestParam(name = "scope", required = false) final String scope) {
        String[] credentials = basicCredentials(authorization);
        ServiceToken token = serviceTokenService.issue(credentials[0], credentials[1], grantType, scope);

        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.PRAGMA, "no-cache")
                .body(new ServiceTokenResponseDto(
                        token.value(), "Bearer", token.ttl().toSeconds(), String.join(" ", token.scopes())));
    }

    @ExceptionHandler(ServiceTokenException.class)
    public ResponseEntity<Map<String, String>> handle(final ServiceTokenException ex) {
        ResponseEntity.BodyBuilder response = ResponseEntity.status(ex.getStatus())
                .cacheControl(CacheControl.noStore())
                .contentType(MediaType.APPLICATION_JSON);
        if ("invalid_client".equals(ex.getError())) {
            response.header(HttpHeaders.WWW_AUTHENTICATE, "Basic realm=\"identity-service\"");
        }
        return response.body(Map.of("error", ex.getError(), "error_description", ex.getMessage()));
    }

    private static String[] basicCredentials(String authorization) {
        if (authorization == null || !authorization.regionMatches(true, 0, BASIC_PREFIX, 0, BASIC_PREFIX.length())) {
            throw ServiceTokenException.invalidClient();
        }
        String decoded;
        try {
            decoded = new String(Base64.getDecoder().decode(authorization.substring(BASIC_PREFIX.length()).trim()),
                    StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            throw ServiceTokenException.invalidClient();
        }
        int colon = decoded.indexOf(':');
        if (colon <= 0) {
            throw ServiceTokenException.invalidClient();
        }
        try {
            return new String[] {
                    URLDecoder.decode(decoded.substring(0, colon), StandardCharsets.UTF_8),
                    URLDecoder.decode(decoded.substring(colon + 1), StandardCharsets.UTF_8)
            };
        } catch (IllegalArgumentException e) {
            throw ServiceTokenException.invalidClient();
        }
    }
}
