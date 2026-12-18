package com.socialplatform.user_service.event;

import java.time.Instant;
import java.util.UUID;

/**
 * User Service'in yayınladığı event sözleşmeleri. Her event'te {@code eventId} bulunur:
 * Kafka at-least-once teslim ettiği için tüketiciler bununla idempotent davranabilir.
 */
public final class UserEvents {

    private UserEvents() {}

    public record UserRegisteredEvent(UUID eventId, UUID userId, String username, Instant occurredAt) {
        public static UserRegisteredEvent of(UUID userId, String username) {
            return new UserRegisteredEvent(UUID.randomUUID(), userId, username, Instant.now());
        }
    }

    public record UserFollowedEvent(UUID eventId, UUID followerId, String followerUsername,
                                    UUID followeeId, Instant occurredAt) {
        public static UserFollowedEvent of(UUID followerId, String followerUsername, UUID followeeId) {
            return new UserFollowedEvent(UUID.randomUUID(), followerId, followerUsername, followeeId, Instant.now());
        }
    }

    public record UserUnfollowedEvent(UUID eventId, UUID followerId, UUID followeeId, Instant occurredAt) {
        public static UserUnfollowedEvent of(UUID followerId, UUID followeeId) {
            return new UserUnfollowedEvent(UUID.randomUUID(), followerId, followeeId, Instant.now());
        }
    }
}
