package com.socialplatform.user_service.dto;

import com.socialplatform.user_service.entity.User;

import java.util.UUID;

public record UserSummary(UUID id, String username, String displayName) {
    public static UserSummary from(User u) {
        return new UserSummary(u.getId(), u.getUsername(), u.getDisplayName());
    }
}
