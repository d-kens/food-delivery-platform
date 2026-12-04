package com.example.identity_service.controller;

import com.example.identity_service.AbstractIntegrationTest;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jwt.SignedJWT;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = {
        "security.service-clients.clients.dispatch-service.secret-hash=$2y$04$/3zKja08Cfr0qYEwGBjcIulbwRSjJ7QdT8bg1RTr0v3zZ92A36.EO",
        "security.service-clients.clients.dispatch-service.scopes=users:read,users:roles:write"
})
class ServiceTokenIT extends AbstractIntegrationTest {

    private static final String SECRET = "dispatch-secret";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JsonMapper jsonMapper;

    @Test
    void serviceToken_isVerifiableWithJwks_andCarriesScopes() throws Exception {
        String accessToken = requestToken(SECRET, "users:read");

        var jwks = JWKSet.parse(mockMvc.perform(get("/.well-known/jwks.json"))
                .andReturn().getResponse().getContentAsString());
        var key = jwks.getKeyByKeyId(SignedJWT.parse(accessToken).getHeader().getKeyID());
        var jwt = NimbusJwtDecoder.withPublicKey(key.toRSAKey().toRSAPublicKey()).build().decode(accessToken);

        assertThat(jwt.getSubject()).isEqualTo("dispatch-service");
        assertThat(jwt.getClaimAsString("client_id")).isEqualTo("dispatch-service");
        assertThat(jwt.getClaimAsString("scope")).isEqualTo("users:read");
        assertThat(jwt.hasClaim("roles")).isFalse();
        assertThat(jwt.getExpiresAt()).isEqualTo(jwt.getIssuedAt().plusSeconds(300));
    }

    @Test
    void serviceToken_cannotCallUserEndpoints() throws Exception {
        String accessToken = requestToken(SECRET, null);

        mockMvc.perform(get("/users/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/users").header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken))
                .andExpect(status().isForbidden());
    }

    @Test
    void serviceToken_isRefused_forWrongSecret() throws Exception {
        mockMvc.perform(post("/auth/service-token")
                        .header(HttpHeaders.AUTHORIZATION, basic("wrong"))
                        .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .param("grant_type", "client_credentials"))
                .andExpect(status().isUnauthorized());
    }

    private String requestToken(String secret, String scope) throws Exception {
        var request = post("/auth/service-token")
                .header(HttpHeaders.AUTHORIZATION, basic(secret))
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .param("grant_type", "client_credentials");
        if (scope != null) {
            request.param("scope", scope);
        }
        String body = mockMvc.perform(request)
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return jsonMapper.readTree(body).get("access_token").asString();
    }

    private static String basic(String secret) {
        String raw = "dispatch-service:" + secret;
        return "Basic " + Base64.getEncoder().encodeToString(raw.getBytes(StandardCharsets.UTF_8));
    }
}
