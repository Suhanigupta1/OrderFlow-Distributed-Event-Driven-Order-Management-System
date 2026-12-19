package com.orderflow.user.service;

import com.orderflow.user.dto.UserResponse;
import com.orderflow.user.repository.UserRepository;
import org.springframework.security.authentication.InsufficientAuthenticationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
public class UserService {
    private final UserRepository users;

    public UserService(UserRepository users) {
        this.users = users;
    }

    @Transactional(readOnly = true)
    public UserResponse profile(UUID authenticatedId) {
        var account = users.findById(authenticatedId)
                .orElseThrow(() -> new InsufficientAuthenticationException("Account unavailable"));
        return new UserResponse(account.getId(), account.getName(), account.getEmail(), account.getRole());
    }
}
