package com.socialplatform.notification_service.document;

import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;
import java.util.UUID;

@Document(collection = "notifications")
@CompoundIndex(name = "recipient_time_idx", def = "{'recipientId': 1, 'createdAt': -1}")
@CompoundIndex(name = "recipient_unread_idx", def = "{'recipientId': 1, 'read': 1}")
public class Notification {

    @Id
    private String id;

    private UUID recipientId;
    private NotificationType type;
    private String message;
    private String actorUsername;
    private String referenceId;
    private boolean read = false;

    /** Kaynak event + alıcı: Kafka tekrar teslim etse bile aynı bildirim iki kez oluşmaz. */
    @Indexed(unique = true, sparse = true)
    private String dedupKey;

    /** 90 gün sonra MongoDB TTL index'i ile otomatik silinir (veri minimizasyonu). */
    @Indexed(expireAfter = "90d")
    private Instant createdAt = Instant.now();

    /**
     * NEW_MESSAGE artık üretilmiyor; mevcut (en fazla 90 günlük) kayıtlar okunabilsin diye enum'da kalır.
     */
    public enum NotificationType { USER_WELCOME, NEW_FOLLOWER, POST_LIKED, POST_COMMENTED, NEW_MESSAGE }

    protected Notification() {}

    public Notification(UUID recipientId, NotificationType type, String message, String actorUsername,
                        String referenceId, String dedupKey) {
        this.recipientId = recipientId;
        this.type = type;
        this.message = message;
        this.actorUsername = actorUsername;
        this.referenceId = referenceId;
        this.dedupKey = dedupKey;
    }

    public String getId() { return id; }
    public UUID getRecipientId() { return recipientId; }
    public NotificationType getType() { return type; }
    public String getMessage() { return message; }
    public String getActorUsername() { return actorUsername; }
    public String getReferenceId() { return referenceId; }
    public boolean isRead() { return read; }
    public Instant getCreatedAt() { return createdAt; }
}
