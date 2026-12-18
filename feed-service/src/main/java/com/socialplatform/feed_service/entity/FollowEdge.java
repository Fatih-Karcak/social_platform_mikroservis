package com.socialplatform.feed_service.entity;

import jakarta.persistence.*;

import java.io.Serializable;
import java.util.UUID;

@Entity
@Table(name = "follow_edges")
public class FollowEdge {

    @EmbeddedId
    private Key id;

    protected FollowEdge() {}

    public Key getId() { return id; }

    @Embeddable
    public record Key(
            @Column(name = "follower_id") UUID followerId,
            @Column(name = "followee_id") UUID followeeId
    ) implements Serializable {}
}
