package com.socialplatform.messaging_service.event;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record MessageSentEvent(
        UUID eventId,
        String messageId,
        String conversationId,
        UUID senderId,
        String senderUsername,
        List<UUID> recipientIds,
        String contentPreview,
        Instant occurredAt
) {}
