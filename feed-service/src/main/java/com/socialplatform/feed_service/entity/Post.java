package com.socialplatform.feed_service.entity;

import jakarta.persistence.*;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "posts",indexes = {@Index(name = "idx_post_author",columnList = "author_id"),
@Index(name = "idx_post_created",columnList = "created_at")
})

public class Post {
    @Id
    @GeneratedValue
    private UUID id;

    @Column(name = "author_id",nullable = false)
    private UUID authorId;
    @Column(name = "author_username",nullable = false)
    private String authorUsername;
    @Column(nullable = false,length = 2000)
    private String content;
    @Column(name = "media_url")
    private String mediaUrl;
    @Column(name = "like_count",nullable = false)
    private long likeCount=0;
    @Column(name = "comment_count",nullable = false)
    private long commentCount=0;        // YORUM SAYISI
    @Column(name = "created_at",nullable = false,updatable = false)
    private Instant createdAt=Instant.now();
    @Version
    private long version;

    protected Post(){}
    public Post(UUID authorId,String authorUsername,String content,String mediaUrl){
    this.authorId=authorId;
    this.authorUsername=authorUsername;
    this.content=content;
    this.mediaUrl=mediaUrl;
    }

    public UUID getId() { return id; }
    public UUID getAuthorId() { return authorId; }
    public String getAuthorUsername() { return authorUsername; }
    public String getContent() { return content; }
    public String getMediaUrl() { return mediaUrl; }
    public long getLikeCount() { return likeCount; }
    public void incrementLikeCount() { this.likeCount++; }
    public void decrementLikeCount() { this.likeCount = Math.max(0, this.likeCount - 1); }
    public long getCommentCount() { return commentCount; }
    public void incrementCommentCount() { this.commentCount++; }
    public Instant getCreatedAt() { return createdAt; }





}
