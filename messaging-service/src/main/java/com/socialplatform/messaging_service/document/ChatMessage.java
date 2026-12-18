package com.socialplatform.messaging_service.document;

import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;
import java.util.UUID;

@Document(collection = "chat_messages")
@CompoundIndex(name = "conversation_id_idx", def = "{'conversationId': 1, '_id': -1}")
public class ChatMessage {

    @Id
    private String id;
    private String conversationId;
    private UUID senderId;
    private String senderUsername;
    private String content;
    private MessageType type = MessageType.TEXT;
    private Instant sentAt = Instant.now();
    /** İstemcinin ürettiği id: ağ hatasında tekrar gönderimde çift mesajı önler ve optimistic UI eşleşmesi sağlar. */
    private String clientMessageId;

    public enum MessageType { TEXT, IMAGE, SYSTEM }

    protected ChatMessage() {}

    public ChatMessage(String conversationId, UUID senderId, String senderUsername, String content,
                       String clientMessageId) {
        this.conversationId = conversationId;
        this.senderId = senderId;
        this.senderUsername = senderUsername;
        this.content = content;
        this.clientMessageId = clientMessageId;
    }

    public String getId() { return id; }
    public String getConversationId() { return conversationId; }
    public UUID getSenderId() { return senderId; }
    public String getSenderUsername() { return senderUsername; }
    public String getContent() { return content; }
    public MessageType getType() { return type; }
    public Instant getSentAt() { return sentAt; }
    public String getClientMessageId() { return clientMessageId; }
}
