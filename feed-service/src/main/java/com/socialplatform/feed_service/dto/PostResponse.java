package com.socialplatform.feed_service.dto;

import java.time.Instant;
import java.util.UUID;

public record PostResponse(
        UUID id,
        UUID authorId,
        String authorUsername,
        String content,
        UUID mediaId,
        long likeCount,
        long commentCount,
        Instant createdAt,
        boolean likedByCurrentUser
) {}
