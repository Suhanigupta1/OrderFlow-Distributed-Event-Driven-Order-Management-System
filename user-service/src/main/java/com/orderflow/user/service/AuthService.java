package com.orderflow.user.service;

import com.orderflow.user.dto.RegisterRequest;
import com.orderflow.user.dto.AuthResponse;
import com.orderflow.user.dto.LoginRequest;
import com.orderflow.user.security.TokenIssuer;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import com.orderflow.user.dto.UserResponse;
import com.orderflow.user.entity.User;
import com.orderflow.user.exception.DuplicateEmailException;
import com.orderflow.user.repository.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.util.UUID;

@Service
public class AuthService {
    private static final Logger log = LoggerFactory.getLogger(AuthService.class);
    private final UserRepository users;
    private final PasswordEncoder encoder;

    private final AuthenticationManager authentication;
    private final TokenIssuer tokens;

    public AuthService(UserRepository users, PasswordEncoder encoder,
                       AuthenticationManager authentication, TokenIssuer tokens) {
        this.authentication = authentication;
        this.tokens = tokens;
        this.users = users;
        this.encoder = encoder;
    }

    public AuthResponse login(LoginRequest request) {
        var credentials = UsernamePasswordAuthenticationToken.unauthenticated(request.email(), request.password());
        var principal = authentication.authenticate(credentials);
        return tokens.issue(principal);
    }

    public UserResponse register(RegisterRequest request) {
        var customer = new User(request.name(), request.email(), encoder.encode(request.password()));
        var id = UUID.randomUUID();
        if (users.insertCustomer(id, customer.getName(), customer.getEmail(), customer.getPasswordHash()) == 0) {
            throw new DuplicateEmailException();
        }
        log.info("Registered customer id={}", id);
        return new UserResponse(id, customer.getName(), customer.getEmail(), customer.getRole());
    }
}
