package com.socialplatform.media_service.entity;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "media_assets", indexes = {
        @Index(name = "idx_media_owner", columnList = "owner_id")
})

public class MediaAsset {

    @Id
    @GeneratedValue
    private UUID id;

    @Column(name = "owner_id", nullable = false)
    private UUID ownerId;

    @Column(name = "original_filename", nullable = false)
    private String originalFilename;

    @Column(name = "bucket_key", nullable = false, unique = true)
    private String bucketKey; // MinIO içindeki dosya yolu

    @Column(name = "thumbnail_key")
    private String thumbnailKey;

    @Column(name = "content_type", nullable = false)
    private String contentType;

    @Column(name = "size_bytes", nullable = false)
    private long sizeBytes;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private ProcessingStatus status = ProcessingStatus.UPLOADED;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "status_changed_at", nullable = false)
    private Instant statusChangedAt = Instant.now();

    public enum ProcessingStatus { UPLOADED, PROCESSING, READY, FAILED }

    protected MediaAsset() {}

    public MediaAsset(UUID ownerId, String originalFilename, String bucketKey,
                      String contentType, long sizeBytes) {
        this.ownerId = ownerId;
        this.originalFilename = originalFilename;
        this.bucketKey = bucketKey;
        this.contentType = contentType;
        this.sizeBytes = sizeBytes;
    }

    public UUID getId() { return id; }
    public UUID getOwnerId() { return ownerId; }
    public String getOriginalFilename() { return originalFilename; }
    public String getBucketKey() { return bucketKey; }
    public String getThumbnailKey() { return thumbnailKey; }
    public void setThumbnailKey(String thumbnailKey) { this.thumbnailKey = thumbnailKey; }
    public String getContentType() { return contentType; }
    public long getSizeBytes() { return sizeBytes; }
    public ProcessingStatus getStatus() { return status; }
    public void setStatus(ProcessingStatus status) { this.status = status; this.statusChangedAt = Instant.now(); }
    public Instant getCreatedAt() { return createdAt; }





}
