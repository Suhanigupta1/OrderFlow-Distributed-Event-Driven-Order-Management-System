package com.orderflow.user.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import com.orderflow.user.domain.Role;

import java.util.UUID;

@Schema(example = "{\"id\":\"b17e6a54-ad9f-40dc-a0d5-1f9ec4571f21\",\"name\":\"Sam\",\"email\":\"sam@example.org\",\"role\":\"CUSTOMER\"}")
public record UserResponse(UUID id, String name, String email, Role role) {
}
