package com.orderflow.user.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.nio.charset.StandardCharsets;

@Schema(example = "{\"name\":\"Sam\",\"email\":\"sam@example.org\",\"password\":\"local-example-only\"}")
public record RegisterRequest(
        @NotBlank @Size(max = 100) @Pattern(regexp = "[^\\x00]*") String name,
        @NotBlank @Email @Size(max = 254) @Pattern(regexp = "[^\\x00]*") String email,
        @JsonProperty(access = JsonProperty.Access.WRITE_ONLY)
        @NotBlank @Size(min = 12, max = 72) String password) {

    public RegisterRequest {
        if (name != null) name = name.strip();
        if (email != null) email = email.strip();
    }

    @Schema(hidden = true)
    @AssertTrue(message = "Password must fit within 72 UTF-8 bytes")
    public boolean isPasswordWithinByteLimit() {
        return password == null || password.getBytes(StandardCharsets.UTF_8).length <= 72;
    }

    @Override
    public String toString() {
        return "RegisterRequest[redacted]";
    }
}
