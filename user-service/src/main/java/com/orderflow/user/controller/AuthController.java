package com.orderflow.user.controller;

import com.orderflow.user.dto.RegisterRequest;
import com.orderflow.user.dto.LoginRequest;
import com.orderflow.user.dto.AuthResponse;
import org.springframework.http.ResponseEntity;
import org.springframework.http.CacheControl;
import com.orderflow.user.dto.UserResponse;
import com.orderflow.user.service.AuthService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {
    private final AuthService auth;

    public AuthController(AuthService auth) {
        this.auth = auth;
    }

    @PostMapping("/login")
    public ResponseEntity<AuthResponse> login(@Valid @RequestBody LoginRequest request) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(auth.login(request));
    }

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    public UserResponse register(@Valid @RequestBody RegisterRequest request) {
        return auth.register(request);
    }
}
