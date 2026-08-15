package com.socialplatform.media_service.service;
import com.socialplatform.media_service.dto.MediaAssetResponse;
import com.socialplatform.media_service.entity.MediaAsset;
import com.socialplatform.media_service.repository.MediaAssetRepository;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.util.NoSuchElementException;
import java.util.UUID;

@Service
public class MediaService {

    private final MediaAssetRepository mediaAssetRepository;
    private final StorageService storageService;
    private final ThumbnailService thumbnailService;

    public MediaService(MediaAssetRepository mediaAssetRepository,
                        StorageService storageService,
                        ThumbnailService thumbnailService) {
        this.mediaAssetRepository = mediaAssetRepository;
        this.storageService = storageService;
        this.thumbnailService = thumbnailService;
    }

    public MediaAssetResponse upload(UUID ownerId, MultipartFile file) {
        if (file.isEmpty()) {
            throw new IllegalArgumentException("Dosya boş olamaz");
        }

        String key = "uploads/" + UUID.randomUUID() + "-" + file.getOriginalFilename();
        storageService.upload(key, file);

        MediaAsset asset = new MediaAsset(
                ownerId, file.getOriginalFilename(), key, file.getContentType(), file.getSize());
        asset = mediaAssetRepository.save(asset);

        // Yükleme isteği hemen döner, thumbnail arka planda üretilir
        thumbnailService.processAsync(asset.getId());

        return toResponse(asset);
    }

    public MediaAssetResponse getById(UUID id) {
        MediaAsset asset = mediaAssetRepository.findById(id)
                .orElseThrow(() -> new NoSuchElementException("Medya bulunamadı: " + id));
        return toResponse(asset);
    }

    private MediaAssetResponse toResponse(MediaAsset asset) {
        return new MediaAssetResponse(
                asset.getId(),
                asset.getOriginalFilename(),
                storageService.getPublicUrl(asset.getBucketKey()),
                asset.getThumbnailKey() != null ? storageService.getPublicUrl(asset.getThumbnailKey()) : null,
                asset.getContentType(),
                asset.getSizeBytes(),
                asset.getStatus().name(),
                asset.getCreatedAt()
        );
    }
}