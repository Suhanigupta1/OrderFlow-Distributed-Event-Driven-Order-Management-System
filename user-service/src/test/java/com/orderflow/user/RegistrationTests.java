package com.orderflow.user;

import com.fasterxml.jackson.databind.JsonNode;
import com.orderflow.user.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.Map;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Testcontainers
class RegistrationTests {
    @Container
    @ServiceConnection
    static final PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

    private static final String URL = "/api/v1/auth/register";
    private static final String PASSWORD = "only-for-this-test";
    @Autowired TestRestTemplate client;
    @Autowired UserRepository users;
    @Autowired PasswordEncoder encoder;

    private Map<String, String> request(String email) {
        return Map.of("name", " Sam ", "email", email, "password", PASSWORD);
    }

    @Test
    void registersCustomerAndRejectsCaseVariant() {
        var result = client.postForEntity(URL, request(" Sam@Example.org "), JsonNode.class);
        assertThat(result.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        var user = users.findByEmailIgnoreCase("sam@example.org").orElseThrow();
        assertThat(encoder.matches(PASSWORD, user.getPasswordHash())).isTrue();
        var body = result.getBody();
        assertThat(body.size()).isEqualTo(4);
        assertThat(body.path("id").asText()).isEqualTo(user.getId().toString());
        assertThat(body.path("name").asText()).isEqualTo("Sam");
        assertThat(body.path("email").asText()).isEqualTo("sam@example.org");
        assertThat(body.path("role").asText()).isEqualTo("CUSTOMER");
        var duplicate = client.postForEntity(URL, request("SAM@example.org"), JsonNode.class);
        assertThat(duplicate.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(duplicate.getBody().path("code").asText()).isEqualTo("EMAIL_ALREADY_EXISTS");
    }

    @ParameterizedTest
    @ValueSource(strings = {"short", "界界界界界界界界界界界界界界界界界界界界界界界界界"})
    void rejectsInvalidPasswordsWithoutEchoingSecrets(String secret) {
        var payload = Map.of("name", "Sam", "email", "bad@example.org", "password", secret);
        var response = client.postForEntity(URL, payload, String.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
        assertThat(response.getBody()).contains("password").doesNotContain(secret);
    }

    @Test
    void rejectsClientAssignedRoleAndInvalidFields() {
        var elevated = Map.of("name", "Sam", "email", "admin@example.org", "password", PASSWORD, "role", "ADMIN");
        assertThat(client.postForEntity(URL, elevated, String.class).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(users.findByEmailIgnoreCase("admin@example.org")).isEmpty();
        var invalid = Map.of("name", " ", "email", "broken", "password", PASSWORD);
        var result = client.postForEntity(URL, invalid, String.class);
        assertThat(result.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(result.getBody()).contains("name", "email").doesNotContain(PASSWORD);
    }

    @Test
    void concurrentRegistrationsCreateOnlyOneAccount() throws Exception {
        var start = new CyclicBarrier(2);
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            var first = pool.submit(() -> {
                start.await(5, TimeUnit.SECONDS);
                return client.postForEntity(URL, request("race@example.org"), String.class).getStatusCode().value();
            });
            var second = pool.submit(() -> {
                start.await(5, TimeUnit.SECONDS);
                return client.postForEntity(URL, request("RACE@example.org"), String.class).getStatusCode().value();
            });
            assertThat(java.util.List.of(first.get(20, TimeUnit.SECONDS), second.get(20, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(201, 409);
        }
        assertThat(users.findByEmailIgnoreCase("race@example.org")).isPresent();
    }
}
