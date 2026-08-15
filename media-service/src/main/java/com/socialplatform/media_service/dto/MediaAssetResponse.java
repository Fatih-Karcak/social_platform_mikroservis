package com.socialplatform.media_service.dto;

import java.time.Instant;
import java.util.UUID;

public record MediaAssetResponse (
    UUID id,
    String originalFilename,
    String url,
    String thumbnailUrl,
    String contentType,
    long sizeBytes,
    String status,
    Instant createdAt




){}