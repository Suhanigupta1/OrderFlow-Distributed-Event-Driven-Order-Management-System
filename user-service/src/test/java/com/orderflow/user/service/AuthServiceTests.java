package com.orderflow.user.service;

import com.orderflow.user.dto.AuthResponse;
import com.orderflow.user.dto.LoginRequest;
import com.orderflow.user.dto.RefreshTokenRequest;
import com.orderflow.user.dto.RegisterRequest;
import com.orderflow.user.repository.UserRepository;
import com.orderflow.user.security.TokenIssuer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.UUID;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AuthServiceTests {
    @Mock UserRepository users;
    @Mock PasswordEncoder encoder;
    @Mock AuthenticationManager authentication;
    @Mock TokenIssuer tokens;
    @InjectMocks AuthService service;

    @Test
    void rejectedCredentialsCannotIssueTokens() {
        when(authentication.authenticate(any())).thenThrow(new BadCredentialsException("invalid"));
        assertThatThrownBy(() -> service.login(new LoginRequest("sam@example.org", "wrong")))
                .isInstanceOf(BadCredentialsException.class);
        verifyNoInteractions(tokens);
    }

    @Test
    void registrationPersistsOnlyTheEncodedPassword() {
        when(encoder.encode("test-credential")).thenReturn("encoded");
        when(users.insertCustomer(any(UUID.class), eq("Sam"), eq("sam@example.org"), eq("encoded")))
                .thenReturn(1);
        var result = service.register(new RegisterRequest(" Sam ", "SAM@example.org", "test-credential"));
        verify(users).insertCustomer(result.id(), "Sam", "sam@example.org", "encoded");
        assertThat(result.role().name()).isEqualTo("CUSTOMER");
    }

    @Test
    void credentialRecordsRedactTheirStringRepresentations() {
        var secret = "never-print-this";
        assertThat(new LoginRequest("sam@example.org", secret).toString()).doesNotContain(secret);
        assertThat(new RegisterRequest("Sam", "sam@example.org", secret).toString()).doesNotContain(secret);
        assertThat(new RefreshTokenRequest(secret).toString()).doesNotContain(secret);
        assertThat(new AuthResponse(secret, secret, "Bearer", 900).toString()).doesNotContain(secret);
    }
}
