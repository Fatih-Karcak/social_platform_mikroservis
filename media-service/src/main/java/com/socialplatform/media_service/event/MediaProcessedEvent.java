package com.socialplatform.media_service.event;

import java.time.Instant;
import java.util.UUID;

public record MediaProcessedEvent (
    UUID mediaId,
    UUID ownerId,
    String status,
    Instant occurredAt
    ){}
