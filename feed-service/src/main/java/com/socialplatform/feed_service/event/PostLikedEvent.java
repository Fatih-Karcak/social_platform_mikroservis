package com.socialplatform.feed_service.event;

import java.time.Instant;
import java.util.UUID;

public record PostLikedEvent (
        UUID postId,
        UUID postAuthorId,
        UUID likedByUserId,
        String likedByUsername,
        Instant occurredAt



){}
