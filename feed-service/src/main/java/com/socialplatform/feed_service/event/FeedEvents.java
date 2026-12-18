package com.socialplatform.feed_service.event;

import java.time.Instant;
import java.util.UUID;

/** Feed Service'in yayınladığı event'ler. {@code eventId} tüketicilerde idempotency için kullanılır. */
public final class FeedEvents {

    private FeedEvents() {}

    public record PostCreatedEvent(UUID eventId, UUID postId, UUID authorId, String authorUsername,
                                   Instant occurredAt) {}

    public record PostLikedEvent(UUID eventId, UUID postId, UUID postAuthorId, UUID likedByUserId,
                                 String likedByUsername, Instant occurredAt) {}

    public record PostCommentedEvent(UUID eventId, UUID postId, UUID commentId, UUID postAuthorId,
                                     UUID commentAuthorId, String commentAuthorUsername,
                                     String commentPreview, Instant occurredAt) {}

    /** user-service'ten tüketilen event'ler (yalnızca gereken alanlar). */
    public record UserFollowedEvent(UUID eventId, UUID followerId, String followerUsername, UUID followeeId,
                                    Instant occurredAt) {}

    public record UserUnfollowedEvent(UUID eventId, UUID followerId, UUID followeeId, Instant occurredAt) {}
}
