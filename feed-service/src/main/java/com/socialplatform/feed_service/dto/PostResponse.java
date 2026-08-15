package com.socialplatform.feed_service.dto;

import java.time.Instant;
import java.util.UUID;

public record PostResponse (
    UUID id,
    UUID authorId,
    String authorUsername,
    String content,
    String mediaUrl,
    long likeCount,
    long commentCount,
    Instant createdAt,
    boolean likedByCurrentUser

){}

