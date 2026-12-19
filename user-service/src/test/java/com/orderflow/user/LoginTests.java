package com.orderflow.user;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Import;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Testcontainers
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@Import(LoginTests.Probe.class)
class LoginTests {
    @Container
    @ServiceConnection
    static final PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

    @RestController
    static class Probe {
        @GetMapping("/test/identity")
        String identity(Authentication auth) {
            return auth.getName() + auth.getAuthorities();
        }
    }

    private static final String EMAIL = "login@example.org";
    private static final String PASSWORD = "test-password-123";
    @Autowired TestRestTemplate client;
    @Autowired JwtDecoder decoder;
    @Autowired JwtEncoder encoder;
    @Autowired JdbcTemplate jdbc;
    private String id;

    @BeforeAll
    void register() {
        var user = client.postForEntity("/api/v1/auth/register",
                Map.of("name", "Sam", "email", EMAIL, "password", PASSWORD), JsonNode.class);
        assertThat(user.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        id = user.getBody().get("id").asText();
    }

    private ResponseEntity<JsonNode> login(String email, String password) {
        return client.postForEntity("/api/v1/auth/login", Map.of("email", email, "password", password), JsonNode.class);
    }

    private ResponseEntity<String> probe(String token) {
        var headers = new HttpHeaders();
        headers.setBearerAuth(token);
        return client.exchange("/test/identity", HttpMethod.GET, new HttpEntity<>(headers), String.class);
    }

    @Test
    void issuesUsableTokenAndPersistsOnlyRefreshDigest() throws Exception {
        var result = login(" LOGIN@Example.org ", PASSWORD);
        assertThat(result.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(result.getHeaders().getCacheControl()).contains("no-store");
        var body = result.getBody();
        assertThat(body.path("tokenType").asText()).isEqualTo("Bearer");
        assertThat(body.path("expiresIn").asLong()).isEqualTo(900);
        var access = body.get("accessToken").asText();
        var jwt = decoder.decode(access);
        assertThat(jwt.getHeaders().get("alg")).isEqualTo("RS256");
        assertThat(jwt.getSubject()).isEqualTo(id);
        assertThat(jwt.getExpiresAt()).isEqualTo(jwt.getIssuedAt().plusSeconds(900));
        assertThat(jwt.getClaims()).doesNotContainKeys("email", "password", "passwordHash");
        assertThat(probe(access).getBody()).isEqualTo(id + "[ROLE_CUSTOMER]");
        var refresh = body.get("refreshToken").asText();
        assertThat(refresh).matches("[A-Za-z0-9_-]{43}");
        var digest = MessageDigest.getInstance("SHA-256").digest(refresh.getBytes(StandardCharsets.UTF_8));
        assertThat(jdbc.queryForObject("""
                select count(*) from refresh_tokens where token_hash = ? and user_id::text = ?
                and revoked_at is null and expires_at = created_at + interval '7 days'
                """, Integer.class, HexFormat.of().formatHex(digest), id)).isOne();
        assertThat(probe(refresh).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        var signature = access.lastIndexOf('.') + 1;
        var tampered = access.substring(0, signature) + (access.charAt(signature) == 'a' ? 'b' : 'a')
                + access.substring(signature + 1);
        assertThat(probe(tampered).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void doesNotDistinguishUnknownAccountFromIncorrectPassword() {
        var before = jdbc.queryForObject("select count(*) from refresh_tokens", Integer.class);
        var wrong = login(EMAIL, "incorrect");
        var unknown = login("absent@example.org", PASSWORD);
        assertThat(wrong.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(unknown.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(wrong.getBody()).isEqualTo(unknown.getBody());
        assertThat(wrong.getBody().path("code").asText()).isEqualTo("INVALID_CREDENTIALS");
        assertThat(jdbc.queryForObject("select count(*) from refresh_tokens", Integer.class)).isEqualTo(before);
    }

    @Test
    void rejectsInvalidInput() {
        assertThat(login("invalid", PASSWORD).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(login(EMAIL, "界".repeat(25)).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void rejectsSignedTokensOutsideTrustBoundary() {
        var now = Instant.now();
        assertRejected("orderflow-user-service", "orderflow-api", now.minusSeconds(5));
        assertRejected("other", "orderflow-api", now.plusSeconds(60));
        assertRejected("orderflow-user-service", "other", now.plusSeconds(60));
    }

    private void assertRejected(String issuer, String audience, Instant expiry) {
        var claims = JwtClaimsSet.builder().issuer(issuer).audience(List.of(audience))
                .subject(id).issuedAt(Instant.now().minusSeconds(120)).expiresAt(expiry).build();
        var header = JwsHeader.with(SignatureAlgorithm.RS256).build();
        var signed = encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
        assertThat(probe(signed).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }
}
