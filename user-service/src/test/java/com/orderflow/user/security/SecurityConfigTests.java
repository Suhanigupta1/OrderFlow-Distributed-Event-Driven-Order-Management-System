package com.orderflow.user.security;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(SecurityConfigTests.Probe.class)
@Import({SecurityConfig.class, JwtConfig.class, SecurityConfigTests.Probe.class})
class SecurityConfigTests {
    @RestController
    static class Probe {
        @GetMapping("/test/private")
        String privateResource() {
            return "visible";
        }
    }

    @Autowired
    MockMvc mvc;

    @ParameterizedTest
    @ValueSource(strings = {"/test/private", "/api/v1/users/me", "/actuator/env", "/error"})
    void rejectsAnonymousRequests(String path) throws Exception {
        mvc.perform(get(path))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("WWW-Authenticate", "Bearer"))
                .andExpect(header().doesNotExist("Set-Cookie"))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(401));
    }

    @Test
    void rejectsUnverifiedBearerToken() throws Exception {
        mvc.perform(get("/test/private").header("Authorization", "Bearer invalid"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void healthPermissionIsReadOnly() throws Exception {
        mvc.perform(post("/actuator/health")).andExpect(status().isUnauthorized());
    }

    @Test
    void authenticationIsLimitedToOneRequest() throws Exception {
        mvc.perform(get("/test/private").with(user("customer")))
                .andExpect(status().isOk())
                .andExpect(content().string("visible"))
                .andExpect(result -> assertThat(result.getRequest().getSession(false)).isNull());
        mvc.perform(get("/test/private")).andExpect(status().isUnauthorized());
    }

    @Test
    void passwordHashesAreSalted(@Autowired PasswordEncoder encoder) {
        var hash = encoder.encode("test-password");
        assertThat(encoder.encode("test-password")).isNotEqualTo(hash);
        assertThat(encoder.matches("test-password", hash)).isTrue();
        assertThat(encoder.matches("wrong-password", hash)).isFalse();
    }
}
