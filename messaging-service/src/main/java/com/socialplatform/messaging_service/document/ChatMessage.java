package com.socialplatform.messaging_service.document;

import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Mesaj. {@code seq} sohbet içinde kesin ve tekil sıradır (unique index). {@code eventPublished}
 * gömülü outbox bayrağıdır: mesaj ve "yayınlanacak olay" kaydı TEK belge olarak atomik yazılır,
 * {@code MessageEventRelay} bayrağı false olanları Kafka'ya aktarır. Böylece replica set/transaction gerekmez.
 */
@Document(collection = "chat_messages")
public class ChatMessage {

    @Id
    private String id;
    private String conversationId;
    private long seq;
    private UUID senderId;
    private String senderUsername;
    private String content;
    private Instant sentAt = Instant.now();
    /** İstemci üretimli id: ağ hatasında tekrar gönderimde çift mesajı önler, iyimser arayüz eşleşmesini sağlar. */
    private String clientMessageId;
    /** Gönderim anındaki alıcılar (olay yükü için). */
    private List<UUID> recipientIds;
    private boolean eventPublished;

    protected ChatMessage() {}

    public ChatMessage(String conversationId, long seq, UUID senderId, String senderUsername, String content,
                       String clientMessageId, List<UUID> recipientIds) {
        this.conversationId = conversationId;
        this.seq = seq;
        this.senderId = senderId;
        this.senderUsername = senderUsername;
        this.content = content;
        this.clientMessageId = clientMessageId;
        this.recipientIds = List.copyOf(recipientIds);
        this.eventPublished = false;
    }

    public String getId() { return id; }
    public String getConversationId() { return conversationId; }
    public long getSeq() { return seq; }
    public UUID getSenderId() { return senderId; }
    public String getSenderUsername() { return senderUsername; }
    public String getContent() { return content; }
    public Instant getSentAt() { return sentAt; }
    public String getClientMessageId() { return clientMessageId; }
    public List<UUID> getRecipientIds() { return recipientIds == null ? List.of() : recipientIds; }
    public boolean isEventPublished() { return eventPublished; }
}
