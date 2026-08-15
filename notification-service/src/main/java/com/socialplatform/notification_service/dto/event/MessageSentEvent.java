package com.socialplatform.notification_service.dto.event;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record MessageSentEvent(
        String messageId, String conversationId, UUID senderId, String senderUsername,
        List<UUID> recipientIds, String contentPreview, Instant occurredAt
) {}