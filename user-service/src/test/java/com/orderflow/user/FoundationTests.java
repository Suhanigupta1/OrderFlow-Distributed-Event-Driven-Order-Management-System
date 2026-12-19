package com.orderflow.user;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.flywaydb.core.Flyway;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Testcontainers
class FoundationTests {
    @Container
    @ServiceConnection
    static final PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

    @Test
    void migrationCreatesSchemaAndIsRepeatable(@Autowired Flyway flyway, @Autowired JdbcTemplate jdbc) {
        assertThat(jdbc.queryForObject("select count(*) from users", Long.class)).isZero();
        assertThat(flyway.migrate().migrationsExecuted).isZero();
        assertThat(flyway.info().pending()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"/actuator/health", "/actuator/health/liveness", "/actuator/health/readiness"})
    void reportsHealthWithoutCredentials(String path, @Autowired TestRestTemplate client) {
        var response = client.getForEntity(path, String.class);
        assertThat(response.getStatusCode().value()).isEqualTo(200);
        assertThat(response.getBody()).contains("\"UP\"");
    }

    @Test
    void swaggerUiAndConfigurationArePublic(@Autowired TestRestTemplate client) {
        var page = client.getForEntity("/swagger-ui/index.html", String.class);
        assertThat(page.getStatusCode().value()).isEqualTo(200);
        assertThat(page.getBody()).contains("swagger-ui-bundle.js");
        var config = client.getForObject("/v3/api-docs/swagger-config", JsonNode.class);
        assertThat(config.path("url").asText()).isEqualTo("/v3/api-docs");
    }

    @Test
    void contractDescribesOnlyTheFiveUserOperations(@Autowired TestRestTemplate client) {
        var api = client.getForObject("/v3/api-docs", JsonNode.class);
        var paths = api.path("paths");
        assertThat(paths.size()).isEqualTo(5);
        assertThat(api.at("/components/securitySchemes/bearerAuth/scheme").asText()).isEqualTo("bearer");
        assertThat(api.hasNonNull("security")).isFalse();
        for (var action : java.util.List.of("register", "login", "refresh", "logout")) {
            var operation = paths.path("/api/v1/auth/" + action).path("post");
            assertThat(operation.hasNonNull("security")).isFalse();
            assertThat(operation.at("/requestBody/content/application~1json/schema/$ref").asText())
                    .startsWith("#/components/schemas/");
            assertThat(operation.at("/responses/400/$ref").asText()).isEqualTo("#/components/responses/InvalidRequest");
        }
        var profile = paths.path("/api/v1/users/me").path("get");
        assertThat(profile.at("/security/0/bearerAuth").isArray()).isTrue();
        assertThat(profile.path("parameters").size()).isZero();
        assertThat(profile.at("/responses/200/content/application~1json/schema/$ref").asText())
                .isEqualTo("#/components/schemas/UserResponse");
        assertThat(profile.at("/responses/403/$ref").asText()).isEqualTo("#/components/responses/Forbidden");
        assertThat(paths.path("/api/v1/auth/logout").at("/post/responses/204").has("content")).isFalse();
        var schemas = api.at("/components/schemas");
        assertThat(schemas.path("RegisterRequest").path("properties").size()).isEqualTo(3);
        assertThat(schemas.path("UserResponse").path("properties").size()).isEqualTo(4);
        assertThat(schemas.path("LoginRequest").path("example").has("password")).isTrue();
        assertThat(schemas.path("AuthResponse").path("example").has("accessToken")).isTrue();
    }
}
