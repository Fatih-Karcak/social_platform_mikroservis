package com.socialplatform.feed_service.entity;

import jakarta.persistence.*;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

@Entity
@Table(name = "posts")
public class Post {

    @Id
    @GeneratedValue
    private UUID id;

    @Column(name = "author_id", nullable = false)
    private UUID authorId;

    @Column(name = "author_username", nullable = false)
    private String authorUsername;

    @Column(nullable = false, length = 2000)
    private String content;

    @Column(name = "media_id")
    private UUID mediaId;

    /** Sayaçlar yalnızca atomik UPDATE sorgularıyla değişir (bkz. PostRepository), entity üzerinden değil. */
    @Column(name = "like_count", nullable = false, insertable = false, updatable = false)
    private long likeCount;

    @Column(name = "comment_count", nullable = false, insertable = false, updatable = false)
    private long commentCount;

    // Postgres mikro saniye hassasiyetinde saklar; cursor tutarlılığı için baştan kırpılır
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now().truncatedTo(ChronoUnit.MICROS);

    @Version
    private long version;

    protected Post() {}

    public Post(UUID authorId, String authorUsername, String content, UUID mediaId) {
        this.authorId = authorId;
        this.authorUsername = authorUsername;
        this.content = content;
        this.mediaId = mediaId;
    }

    public UUID getId() { return id; }
    public UUID getAuthorId() { return authorId; }
    public String getAuthorUsername() { return authorUsername; }
    public String getContent() { return content; }
    public UUID getMediaId() { return mediaId; }
    public long getLikeCount() { return likeCount; }
    public long getCommentCount() { return commentCount; }
    public Instant getCreatedAt() { return createdAt; }
}
