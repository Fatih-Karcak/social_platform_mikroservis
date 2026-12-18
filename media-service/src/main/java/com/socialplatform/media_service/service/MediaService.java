package com.socialplatform.media_service.service;

import com.socialplatform.media_service.dto.MediaAssetResponse;
import com.socialplatform.media_service.entity.MediaAsset;
import com.socialplatform.media_service.exception.MediaExceptions;
import com.socialplatform.media_service.repository.MediaAssetRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.UUID;

@Service
public class MediaService {

    private static final Logger log = LoggerFactory.getLogger(MediaService.class);
    static final long MAX_BYTES = 10L * 1024 * 1024;

    private final MediaAssetRepository repository;
    private final StorageService storage;
    private final ThumbnailService thumbnailService;
    private final ImageSanitizer sanitizer;

    public MediaService(MediaAssetRepository repository, StorageService storage,
                        ThumbnailService thumbnailService, ImageSanitizer sanitizer) {
        this.repository = repository;
        this.storage = storage;
        this.thumbnailService = thumbnailService;
        this.sanitizer = sanitizer;
    }

    public MediaAssetResponse upload(UUID ownerId, MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new MediaExceptions.InvalidMediaException("Dosya boş olamaz");
        }
        if (file.getSize() > MAX_BYTES) {
            throw new MediaExceptions.InvalidMediaException("Dosya en fazla 10 MB olabilir");
        }
        byte[] raw;
        try {
            raw = file.getBytes();
        } catch (IOException e) {
            throw new MediaExceptions.InvalidMediaException("Dosya okunamadı");
        }

        ImageSanitizer.SanitizedImage image = sanitizer.sanitize(raw);

        // Nesne anahtarı kullanıcı girdisi içermez (path traversal / anahtar çakışması imkânsız)
        String key = "uploads/" + UUID.randomUUID() + "." + image.type().extension;
        storage.put(key, image.data(), image.type().contentType);

        MediaAsset asset = repository.save(new MediaAsset(ownerId, sanitizeFilename(file.getOriginalFilename()),
                key, image.type().contentType, image.data().length));
        thumbnailService.processAsync(asset.getId());
        log.info("Medya yüklendi id={}, owner={}, bytes={}", asset.getId(), ownerId, image.data().length);
        return toResponse(asset);
    }

    public MediaAssetResponse getById(UUID id) {
        return toResponse(find(id));
    }

    public MediaAsset find(UUID id) {
        return repository.findById(id).orElseThrow(() -> new MediaExceptions.NotFoundException("Medya bulunamadı"));
    }

    public void delete(UUID id, UUID requesterId) {
        MediaAsset asset = find(id);
        if (!asset.getOwnerId().equals(requesterId)) {
            throw new MediaExceptions.ForbiddenException("Yalnızca kendi medyanızı silebilirsiniz");
        }
        repository.delete(asset);
        storage.delete(asset.getBucketKey());
        if (asset.getThumbnailKey() != null) {
            storage.delete(asset.getThumbnailKey());
        }
    }

    /** Yalnızca görüntüleme amaçlı saklanır; yol ayırıcıları ve kontrol karakterleri temizlenir. */
    static String sanitizeFilename(String name) {
        if (name == null || name.isBlank()) {
            return "image";
        }
        String base = name.replace('\\', '/');
        base = base.substring(base.lastIndexOf('/') + 1);
        base = base.replaceAll("[\\p{Cntrl}\"<>]", "").strip();
        if (base.isEmpty()) {
            return "image";
        }
        return base.length() > 200 ? base.substring(0, 200) : base;
    }

    public static MediaAssetResponse toResponse(MediaAsset asset) {
        String base = "/api/v1/media/" + asset.getId();
        return new MediaAssetResponse(
                asset.getId(),
                asset.getOriginalFilename(),
                base + "/file",
                asset.getThumbnailKey() != null ? base + "/thumbnail" : null,
                asset.getContentType(),
                asset.getSizeBytes(),
                asset.getStatus().name(),
                asset.getCreatedAt());
    }
}
