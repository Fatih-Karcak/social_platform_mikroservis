package com.socialplatform.messaging_service.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

public final class MessagingDtos {

    private MessagingDtos() {}

    public record SendMessageRequest(
            @NotBlank String conversationId,
            @NotBlank @Size(max = 2000) String content,
            @Size(max = 64) @Pattern(regexp = "^[A-Za-z0-9_-]*$") String clientMessageId
    ) {}

    public record SendRestMessageRequest(
            @NotBlank @Size(max = 2000) String content,
            @Size(max = 64) @Pattern(regexp = "^[A-Za-z0-9_-]*$") String clientMessageId
    ) {}

    public record CreateDirectConversationRequest(@NotNull UUID participantId) {}

    public record CreateGroupConversationRequest(
            @NotBlank @Size(max = 60) String name,
            @NotEmpty @Size(max = 49) Set<@NotNull UUID> participantIds
    ) {}

    public record MessageResponse(
            String id,
            String conversationId,
            UUID senderId,
            String senderUsername,
            String content,
            Instant sentAt,
            String clientMessageId
    ) {}

    public record ConversationResponse(
            String id,
            String type,
            String groupName,
            List<UUID> participantIds,
            Instant createdAt,
            Instant lastMessageAt,
            String lastMessagePreview,
            long unreadCount
    ) {}

    public record ErrorMessage(String error, String clientMessageId) {}
}
