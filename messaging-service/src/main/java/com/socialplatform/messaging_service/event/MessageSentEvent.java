package com.socialplatform.messaging_service.event;

import org.apache.kafka.common.protocol.types.Field;

import java.time.Instant;
import java.util.UUID;

public record MessageSentEvent (
        String messageId,
        String conversationId,
        UUID senderId,
        String senderUsername,
        java.util.List<UUID> recipientIds,       //  alan kişinin idleri
        String contentPreview,                               // içerik önizlemesi
        Instant occurredAt                  //

){}
