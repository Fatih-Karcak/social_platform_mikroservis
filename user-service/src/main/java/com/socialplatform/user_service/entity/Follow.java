package com.socialplatform.user_service.entity;

import jakarta.persistence.*;

import java.io.Serializable;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "follows")
public class Follow {

    @EmbeddedId
    private FollowId id;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    protected Follow() {}

    public Follow(UUID followerId, UUID followeeId) {
        this.id = new FollowId(followerId, followeeId);
    }

    public FollowId getId() { return id; }
    public Instant getCreatedAt() { return createdAt; }

    @Embeddable
    public record FollowId(
            @Column(name = "follower_id", nullable = false) UUID followerId,
            @Column(name = "followee_id", nullable = false) UUID followeeId
    ) implements Serializable {}
}
