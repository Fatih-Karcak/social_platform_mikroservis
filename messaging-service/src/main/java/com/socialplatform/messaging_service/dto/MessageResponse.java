package com.socialplatform.messaging_service.dto;

import java.time.Instant;
import java.util.UUID;

public record MessageResponse (
   String id,
   String conversationId,
    UUID senderId,
    String senderUsername,
    String content,
    Instant sentAt

){}


