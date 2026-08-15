package com.socialplatform.feed_service.entity;

import jakarta.persistence.*;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "likes", uniqueConstraints = {
        @UniqueConstraint(columnNames = {"post_id", "user_id"}) // aynı kullanıcı bir postu 2 kere beğenemez
})
public class Like {

@Id
    @GeneratedValue
    private UUID id;

    @Column(name = "post_id",nullable = false)
    private UUID postId;
    @Column(name = "user_id",nullable = false)
    private UUID userId;
    @Column(name = "created_at",nullable = false)
    private Instant createdAt= Instant.now();
    protected Like(){}
    public Like(UUID postId, UUID userId) {
        this.postId = postId;
        this.userId = userId;
    }

    public UUID getId() { return id; }
    public UUID getPostId() { return postId; }
    public UUID getUserId() { return userId; }


}
