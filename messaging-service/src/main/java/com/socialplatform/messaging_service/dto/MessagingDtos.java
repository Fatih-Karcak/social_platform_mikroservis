package com.socialplatform.messaging_service.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public final class MessagingDtos {

    public static final int MAX_CONTENT = 2000;
    public static final int MAX_GROUP_SIZE = 50;
    private static final String ID_PATTERN = "^[A-Za-z0-9_-]*$";

    private MessagingDtos() {}

    // ---------------------------------------------------------------- istekler
    public record SendMessageRequest(
            @NotBlank @Pattern(regexp = "^[a-f0-9]{24}$") String conversationId,
            @NotBlank @Size(max = MAX_CONTENT) String content,
            @Size(max = 64) @Pattern(regexp = ID_PATTERN) String clientMessageId) {}

    public record SendRestMessageRequest(
            @NotBlank @Size(max = MAX_CONTENT) String content,
            @Size(max = 64) @Pattern(regexp = ID_PATTERN) String clientMessageId) {}

    /** İletildi/okundu bildirimi: "bu sıraya kadar". */
    public record ReceiptRequest(
            @NotBlank @Pattern(regexp = "^[a-f0-9]{24}$") String conversationId,
            @Min(1) long seq) {}

    public record ReadRequest(@Min(1) Long seq) {}

    public record CreateDirectConversationRequest(@NotNull UUID participantId) {}

    public record CreateGroupConversationRequest(
            @NotBlank @Size(max = 60) String name,
            @NotEmpty @Size(max = MAX_GROUP_SIZE - 1) Set<@NotNull UUID> participantIds) {}

    // ---------------------------------------------------------------- yanıtlar
    public record MessageResponse(
            String id,
            String conversationId,
            long seq,
            UUID senderId,
            String senderUsername,
            String content,
            Instant sentAt,
            String clientMessageId) {}

    public record ConversationResponse(
            String id,
            String type,
            String groupName,
            List<UUID> participantIds,
            Instant createdAt,
            Instant lastMessageAt,
            String lastMessagePreview,
            UUID lastSenderId,
            long lastMessageSeq,
            long unreadCount,
            /* üye → okuduğu son sıra (okundu bilgisi) */
            Map<UUID, Long> readSeq,
            /* üye → cihazına iletilen son sıra (iletildi bilgisi) */
            Map<UUID, Long> deliveredSeq) {}

    public record ConversationPage(List<ConversationResponse> items, String nextCursor) {}

    // ---------------------------------------------------------------- gerçek zamanlı olaylar (/user/queue/messages)
    /** Tek kuyrukta türlendirilmiş olaylar: istemci {@code type} alanına göre işler. */
    public sealed interface RealtimeEvent permits MessageEvent, ReceiptEvent, ConversationEvent {
        String type();
    }

    public record MessageEvent(String type, MessageResponse message) implements RealtimeEvent {
        public MessageEvent(MessageResponse message) { this("message", message); }
    }

    public record ReceiptEvent(String type, String conversationId, UUID userId, long readSeq, long deliveredSeq)
            implements RealtimeEvent {
        public ReceiptEvent(String conversationId, UUID userId, long readSeq, long deliveredSeq) {
            this("receipt", conversationId, userId, readSeq, deliveredSeq);
        }
    }

    /** Yeni sohbet: diğer katılımcıların listesinde sayfa yenilemeden belirir. */
    public record ConversationEvent(String type, String conversationId) implements RealtimeEvent {
        public ConversationEvent(String conversationId) { this("conversation", conversationId); }
    }

    public record ErrorMessage(String error, String clientMessageId) {}
}
