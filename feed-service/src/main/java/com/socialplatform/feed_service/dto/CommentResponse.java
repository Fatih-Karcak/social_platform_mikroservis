package com.socialplatform.feed_service.dto;


import java.time.Instant;
import java.util.UUID;

public record CommentResponse(
        UUID id,
        UUID postId,
        UUID authorId,
        String authorUsername,
        String content,
        Instant createdAt
) {}