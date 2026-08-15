package com.socialplatform.feed_service.event;

import java.time.Instant;
import java.util.UUID;

public record PostCreatedEvent  (

        UUID postId,
        UUID authorId,
        String authorUsername,
        Instant occurredAt

){}
