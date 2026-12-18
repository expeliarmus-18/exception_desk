package com.exceptiondesk.backend.auth.dto;

import com.exceptiondesk.backend.entity.User;
import com.exceptiondesk.backend.entity.UserRole;
import java.time.Instant;
import java.util.UUID;

public record UserResponse(UUID id, String email, UserRole role, boolean active, Instant createdAt) {
    public static UserResponse from(User user) {
        return new UserResponse(user.getId(), user.getEmail(), user.getRole(),
                user.isActive(), user.getCreatedAt());
    }
}
