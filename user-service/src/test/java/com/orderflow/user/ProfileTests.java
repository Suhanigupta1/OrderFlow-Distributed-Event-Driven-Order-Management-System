package com.orderflow.user;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Testcontainers
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ProfileTests {
    @Container
    @ServiceConnection
    static final PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

    private static final String ME = "/api/v1/users/me";
    private static final String PASSWORD = "profile-test-secret";
    @Autowired TestRestTemplate client;
    @Autowired JdbcTemplate jdbc;
    @Autowired JwtEncoder encoder;
    private String customerId;
    private String adminId;

    @BeforeAll
    void createAccounts() {
        customerId = register("customer");
        adminId = register("admin");
        jdbc.update("update users set role = 'ADMIN' where id = ?", UUID.fromString(adminId));
    }

    private String register(String name) {
        var request = Map.of("name", name, "email", name + "@example.org", "password", PASSWORD);
        return client.postForObject("/api/v1/auth/register", request, JsonNode.class).get("id").asText();
    }

    private String login(String name) {
        var request = Map.of("email", name + "@example.org", "password", PASSWORD);
        return client.postForObject("/api/v1/auth/login", request, JsonNode.class).get("accessToken").asText();
    }

    private ResponseEntity<JsonNode> profile(String token, String otherId) {
        var headers = new HttpHeaders();
        headers.setBearerAuth(token);
        headers.set("X-User-Id", otherId);
        return client.exchange(ME + "?userId=" + otherId, HttpMethod.GET, new HttpEntity<>(headers), JsonNode.class);
    }

    @Test
    void customerCannotSelectAnotherAccountAndSeesCurrentDatabaseValues() {
        var access = login("customer");
        jdbc.update("update users set name = 'Updated' where id = ?", UUID.fromString(customerId));
        var response = profile(access, adminId);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getHeaders().getCacheControl()).contains("no-store");
        var body = response.getBody();
        assertThat(body.size()).isEqualTo(4);
        assertThat(body.path("id").asText()).isEqualTo(customerId);
        assertThat(body.path("name").asText()).isEqualTo("Updated");
        assertThat(body.path("email").asText()).isEqualTo("customer@example.org");
        assertThat(body.path("role").asText()).isEqualTo("CUSTOMER");
    }

    @Test
    void adminAlsoGetsOnlyOwnProfile() {
        var response = profile(login("admin"), customerId);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody().path("id").asText()).isEqualTo(adminId);
        assertThat(response.getBody().path("role").asText()).isEqualTo("ADMIN");
    }

    private String signed(String subject, String role) {
        var now = Instant.now();
        var claims = JwtClaimsSet.builder().issuer("orderflow-user-service").audience(List.of("orderflow-api"))
                .subject(subject).issuedAt(now).expiresAt(now.plusSeconds(120)).claim("roles", List.of(role)).build();
        return encoder.encode(JwtEncoderParameters.from(JwsHeader.with(SignatureAlgorithm.RS256).build(), claims))
                .getTokenValue();
    }

    @Test
    void rejectsSignedTokenWithUnsupportedRole() {
        var denied = profile(signed(customerId, "GUEST"), adminId);
        assertThat(denied.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(denied.getBody().path("status").asInt()).isEqualTo(403);
    }

    @Test
    void rejectsMissingMalformedAndUnknownIdentities() {
        assertThat(client.getForEntity(ME, String.class).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        for (String subject : List.of("invalid", "1-1-1-1-1", UUID.randomUUID().toString())) {
            var denied = profile(signed(subject, "CUSTOMER"), adminId);
            assertThat(denied.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
            assertThat(denied.getHeaders().getFirst(HttpHeaders.WWW_AUTHENTICATE)).isEqualTo("Bearer");
        }
    }
}
