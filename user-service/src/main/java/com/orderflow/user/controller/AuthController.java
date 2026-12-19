package com.orderflow.user.controller;

import com.orderflow.user.dto.RegisterRequest;
import com.orderflow.user.dto.RefreshTokenRequest;
import com.orderflow.user.service.RefreshTokenService;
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

    private final RefreshTokenService sessions;

    public AuthController(AuthService auth, RefreshTokenService sessions) {
        this.sessions = sessions;
        this.auth = auth;
    }

    @PostMapping("/refresh")
    public ResponseEntity<AuthResponse> refresh(@Valid @RequestBody RefreshTokenRequest request) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(sessions.rotate(request.refreshToken()));
    }

    @PostMapping("/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void logout(@Valid @RequestBody RefreshTokenRequest request) {
        sessions.logout(request.refreshToken());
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
