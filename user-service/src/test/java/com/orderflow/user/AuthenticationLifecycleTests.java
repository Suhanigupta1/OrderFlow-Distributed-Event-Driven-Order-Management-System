package com.orderflow.user;

import com.fasterxml.jackson.databind.JsonNode;
import com.orderflow.user.security.TokenIssuer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncodingException;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Testcontainers
@ExtendWith(OutputCaptureExtension.class)
class AuthenticationLifecycleTests {
    @Container
    @ServiceConnection
    static final PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

    @Autowired TestRestTemplate client;
    @Autowired JdbcTemplate jdbc;
    @MockitoSpyBean JwtEncoder encoder;

    private ResponseEntity<JsonNode> post(String action, Map<String, String> body) {
        return client.postForEntity("/api/v1/auth/" + action, body, JsonNode.class);
    }

    private JsonNode registerAndLogin(String email) {
        var password = "test-only-secret";
        var created = post("register", Map.of("email", email, "name", "Sam", "password", password));
        assertThat(created.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        var login = post("login", Map.of("email", email, "password", password));
        assertThat(login.getStatusCode()).isEqualTo(HttpStatus.OK);
        return login.getBody();
    }

    private ResponseEntity<JsonNode> profile(String bearer) {
        var headers = new HttpHeaders();
        headers.setBearerAuth(bearer);
        return client.exchange("/api/v1/users/me", HttpMethod.GET, new HttpEntity<>(headers), JsonNode.class);
    }

    @Test
    void fullLifecyclePreservesAccessUntilJwtExpiryButBlocksRenewalAfterLogout() {
        var email = "lifecycle@example.org";
        var pair = registerAndLogin(email);
        var original = profile(pair.get("accessToken").asText());
        assertThat(original.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(original.getBody().path("email").asText()).isEqualTo(email);
        var refresh = pair.get("refreshToken").asText();
        assertThat(profile(refresh).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        var rotated = post("refresh", Map.of("refreshToken", refresh));
        assertThat(rotated.getStatusCode()).isEqualTo(HttpStatus.OK);
        var access = rotated.getBody().get("accessToken").asText();
        assertThat(access).isNotEqualTo(pair.get("accessToken").asText());
        assertThat(profile(access).getBody()).isEqualTo(original.getBody());
        var session = Map.of("refreshToken", rotated.getBody().get("refreshToken").asText());
        assertThat(post("logout", session).getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
        assertThat(post("refresh", session).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(profile(access).getStatusCode()).isEqualTo(HttpStatus.OK);
    }

    @Test
    void signingFailureRollsBackFlushedRevocationAndAllowsRetry(CapturedOutput output) {
        var token = registerAndLogin("rollback@example.org").get("refreshToken").asText();
        var body = Map.of("refreshToken", token);
        doThrow(new JwtEncodingException("private-provider-diagnostic"))
                .doCallRealMethod().when(encoder).encode(any());

        var failed = post("refresh", body);
        assertThat(failed.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
        assertThat(failed.getBody().path("code").asText()).isEqualTo("TOKEN_ISSUANCE_FAILED");
        assertThat(failed.getBody().toString()).doesNotContain(token, "private-provider-diagnostic");
        assertThat(jdbc.queryForObject("""
                select count(*) from refresh_tokens where token_hash = ? and revoked_at is null
                """, Integer.class, TokenIssuer.digest(token))).isOne();
        assertThat(post("refresh", body).getStatusCode()).isEqualTo(HttpStatus.OK);
        boolean leaked = output.getAll().contains(token) || output.getAll().contains("test-only-secret")
                || output.getAll().contains("private-provider-diagnostic");
        assertThat(leaked).as("Sensitive data in authentication logs").isFalse();
    }
}
