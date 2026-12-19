package com.orderflow.user.dto;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(example = "{\"accessToken\":\"example-access-jwt\",\"refreshToken\":\"example-refresh-token\",\"tokenType\":\"Bearer\",\"expiresIn\":900}")
public record AuthResponse(String accessToken, String refreshToken, String tokenType, long expiresIn) {
    @Override
    public String toString() { return "AuthResponse[redacted]"; }
}
