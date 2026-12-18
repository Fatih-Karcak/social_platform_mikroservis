package com.socialplatform.media_service.service;

import com.socialplatform.media_service.entity.MediaAsset;
import com.socialplatform.media_service.event.MediaProcessedEvent;
import com.socialplatform.media_service.repository.MediaAssetRepository;
import net.coobird.thumbnailator.Thumbnails;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.time.Instant;
import java.util.UUID;

@Service
public class ThumbnailService {

    private static final Logger log = LoggerFactory.getLogger(ThumbnailService.class);
    private static final int THUMB_SIZE = 400;

    private final StorageService storage;
    private final MediaAssetRepository repository;
    private final KafkaTemplate<String, Object> kafkaTemplate;

    public ThumbnailService(StorageService storage, MediaAssetRepository repository,
                            KafkaTemplate<String, Object> kafkaTemplate) {
        this.storage = storage;
        this.repository = repository;
        this.kafkaTemplate = kafkaTemplate;
    }

    /** Upload isteğini bloklamadan arka planda çalışır (AsyncConfig'teki sınırlı thread havuzu). */
    @Async("thumbnailExecutor")
    public void processAsync(UUID mediaAssetId) {
        MediaAsset asset = repository.findById(mediaAssetId).orElse(null);
        if (asset == null) {
            log.warn("Thumbnail için medya bulunamadı: {}", mediaAssetId);
            return;
        }
        try {
            asset.setStatus(MediaAsset.ProcessingStatus.PROCESSING);
            repository.save(asset);

            // Orijinal zaten ImageSanitizer'dan geçmiş, güvenli bir JPEG/PNG
            byte[] original = storage.get(asset.getBucketKey());
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            Thumbnails.of(new ByteArrayInputStream(original))
                    .size(THUMB_SIZE, THUMB_SIZE)
                    .keepAspectRatio(true)
                    .outputFormat("jpg")
                    .outputQuality(0.8)
                    .toOutputStream(output);

            String thumbnailKey = "thumbnails/" + asset.getId() + ".jpg";
            storage.put(thumbnailKey, output.toByteArray(), "image/jpeg");
            asset.setThumbnailKey(thumbnailKey);
            asset.setStatus(MediaAsset.ProcessingStatus.READY);
            repository.save(asset);
            publish(asset, "READY");
        } catch (Exception e) {
            log.error("Medya işleme başarısız: {}", mediaAssetId, e);
            asset.setStatus(MediaAsset.ProcessingStatus.FAILED);
            repository.save(asset);
            publish(asset, "FAILED");
        }
    }

    private void publish(MediaAsset asset, String status) {
        kafkaTemplate.send("media.processed", asset.getId().toString(),
                new MediaProcessedEvent(UUID.randomUUID(), asset.getId(), asset.getOwnerId(), status, Instant.now()));
    }
}
