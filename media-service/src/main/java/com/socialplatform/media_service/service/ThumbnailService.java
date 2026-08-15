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
    private static final int THUMB_WIDTH = 300;
    private static final int THUMB_HEIGHT = 300;

    private final StorageService storageService;
    private final MediaAssetRepository mediaAssetRepository;
    private final KafkaTemplate<String, Object> kafkaTemplate;

    public ThumbnailService(StorageService storageService,
                            MediaAssetRepository mediaAssetRepository,
                            KafkaTemplate<String, Object> kafkaTemplate) {
        this.storageService = storageService;
        this.mediaAssetRepository = mediaAssetRepository;
        this.kafkaTemplate = kafkaTemplate;
    }


    // Ana upload isteğini bloklamadan arka planda çalışır
    @Async("thumbnailExecutor")
    public void processAsync(UUID mediaAssetId) {
        MediaAsset asset = mediaAssetRepository.findById(mediaAssetId)
                .orElseThrow(() -> new IllegalStateException("MediaAsset bulunamadı: " + mediaAssetId));

        try {
            asset.setStatus(MediaAsset.ProcessingStatus.PROCESSING);
            mediaAssetRepository.save(asset);

            // Sadece resim tipleri için thumbnail üret
            if (asset.getContentType().startsWith("image/")) {
                byte[] original = storageService.download(asset.getBucketKey());

                ByteArrayOutputStream output = new ByteArrayOutputStream();
                Thumbnails.of(new ByteArrayInputStream(original))
                        .size(THUMB_WIDTH, THUMB_HEIGHT)
                        .keepAspectRatio(true)
                        .outputFormat("jpg")
                        .toOutputStream(output);

                String thumbnailKey = "thumbnails/" + asset.getId() + ".jpg";
                storageService.uploadBytes(thumbnailKey, output.toByteArray(), "image/jpeg");

                asset.setThumbnailKey(thumbnailKey);
            }

            asset.setStatus(MediaAsset.ProcessingStatus.READY);
            mediaAssetRepository.save(asset);

            publishEvent(asset, "READY");
            log.info("Medya işleme tamamlandı: {}", mediaAssetId);

        } catch (Exception e) {
            log.error("Medya işleme başarısız: {}", mediaAssetId, e);
            asset.setStatus(MediaAsset.ProcessingStatus.FAILED);
            mediaAssetRepository.save(asset);
            publishEvent(asset, "FAILED");
        }
    }

    private void publishEvent(MediaAsset asset, String status) {
        kafkaTemplate.send("media.processed", asset.getId().toString(),
                new MediaProcessedEvent(asset.getId(), asset.getOwnerId(), status, Instant.now()));
    }



}
