package com.orderflow.user.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

@Schema(example = "{\"refreshToken\":\"replace-with-current-refresh-token\"}")
public record RefreshTokenRequest(
        @JsonProperty(access = JsonProperty.Access.WRITE_ONLY)
        @NotBlank @Size(max = 256) String refreshToken) {
    @Override
    public String toString() { return "RefreshTokenRequest[redacted]"; }
}
