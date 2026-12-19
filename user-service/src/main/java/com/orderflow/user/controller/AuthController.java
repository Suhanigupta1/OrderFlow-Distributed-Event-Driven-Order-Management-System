package com.orderflow.user.controller;

import com.orderflow.user.dto.RegisterRequest;
import com.orderflow.user.dto.RefreshTokenRequest;
import com.orderflow.user.service.RefreshTokenService;
import com.orderflow.user.dto.LoginRequest;
import com.orderflow.user.dto.AuthResponse;
import org.springframework.http.ResponseEntity;
import org.springframework.http.CacheControl;
import com.orderflow.user.dto.UserResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import com.orderflow.user.service.AuthService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@Tag(name = "Sessions")
@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {
    private final AuthService auth;

    private final RefreshTokenService sessions;

    public AuthController(AuthService auth, RefreshTokenService sessions) {
        this.sessions = sessions;
        this.auth = auth;
    }

    @Operation(summary = "Rotate the refresh token",
            description = "Replace both tokens after success. Reusing a rotated token revokes the session. Send one request at a time.")
    @ApiResponse(responseCode = "200", description = "Rotate the refresh token", useReturnTypeSchema = true)
    @ApiResponse(responseCode = "400", ref = "#/components/responses/InvalidRequest")
    @ApiResponse(responseCode = "401", ref = "#/components/responses/BadRefresh")
    @ApiResponse(responseCode = "500", ref = "#/components/responses/SigningFailure")
    @PostMapping("/refresh")
    public ResponseEntity<AuthResponse> refresh(@Valid @RequestBody RefreshTokenRequest request) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(sessions.rotate(request.refreshToken()));
    }

    @Operation(summary = "End a refresh session",
            description = "Idempotent. Issued access JWTs remain valid until expiry.")
    @ApiResponse(responseCode = "204", description = "End a refresh session", useReturnTypeSchema = true)
    @ApiResponse(responseCode = "400", ref = "#/components/responses/InvalidRequest")
    @PostMapping("/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void logout(@Valid @RequestBody RefreshTokenRequest request) {
        sessions.logout(request.refreshToken());
    }

    @Operation(summary = "Start a session",
            description = "Returns a signed access JWT and an opaque refresh token. Keep both private.")
    @ApiResponse(responseCode = "200", description = "Start a session", useReturnTypeSchema = true)
    @ApiResponse(responseCode = "400", ref = "#/components/responses/InvalidRequest")
    @ApiResponse(responseCode = "401", ref = "#/components/responses/BadCredentials")
    @ApiResponse(responseCode = "500", ref = "#/components/responses/SigningFailure")
    @PostMapping("/login")
    public ResponseEntity<AuthResponse> login(@Valid @RequestBody LoginRequest request) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(auth.login(request));
    }

    @Operation(summary = "Register a customer",
            description = "Creates a CUSTOMER account. Passwords require at least 12 characters and at most 72 UTF-8 bytes.")
    @ApiResponse(responseCode = "201", description = "Register a customer", useReturnTypeSchema = true)
    @ApiResponse(responseCode = "400", ref = "#/components/responses/InvalidRequest")
    @ApiResponse(responseCode = "409", ref = "#/components/responses/DuplicateEmail")
    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    public UserResponse register(@Valid @RequestBody RegisterRequest request) {
        return auth.register(request);
    }
}
