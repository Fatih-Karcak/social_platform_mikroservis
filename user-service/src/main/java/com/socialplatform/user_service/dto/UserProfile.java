package com.socialplatform.user_service.dto;

import java.time.Instant;
import java.util.UUID;

public record UserProfile(
        UUID id,
        String username,
        String displayName,
        String bio,
        Instant createdAt,
        long followerCount,
        long followingCount,
        boolean followedByMe
) {}
