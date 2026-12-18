package com.socialplatform.notification_service.dto.event;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Diğer servislerden tüketilen event'ler — yalnızca ihtiyaç duyulan alanlar (tolerant reader). */
public final class Events {

    private Events() {}

    public record UserRegisteredEvent(UUID eventId, UUID userId, String username, Instant occurredAt) {}

    public record UserFollowedEvent(UUID eventId, UUID followerId, String followerUsername, UUID followeeId,
                                    Instant occurredAt) {}

    public record PostLikedEvent(UUID eventId, UUID postId, UUID postAuthorId, UUID likedByUserId,
                                 String likedByUsername, Instant occurredAt) {}

    public record PostCommentedEvent(UUID eventId, UUID postId, UUID commentId, UUID postAuthorId,
                                     UUID commentAuthorId, String commentAuthorUsername, String commentPreview,
                                     Instant occurredAt) {}

    public record MessageSentEvent(UUID eventId, String messageId, String conversationId, UUID senderId,
                                   String senderUsername, List<UUID> recipientIds, String contentPreview,
                                   Instant occurredAt) {}
}
