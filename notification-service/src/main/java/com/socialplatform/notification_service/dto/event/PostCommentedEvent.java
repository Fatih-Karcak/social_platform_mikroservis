package com.socialplatform.notification_service.dto.event;

import java.time.Instant;
import java.util.UUID;

public record PostCommentedEvent(
        UUID postId, UUID postAuthorId, UUID commentAuthorId, String commentAuthorUsername,
        String commentPreview, Instant occurredAt
) {}