package com.socialplatform.media_service.service;

import com.socialplatform.common.outbox.OutboxWriter;
import com.socialplatform.media_service.entity.MediaAsset;
import com.socialplatform.media_service.event.MediaProcessedEvent;
import com.socialplatform.media_service.repository.MediaAssetRepository;
import net.coobird.thumbnailator.Thumbnails;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Async;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Küçük resim üretimi. Dayanıklılık:
 * <ul>
 *   <li>İş, koşullu UPDATE ile sahiplenilir (çift işleme yok)</li>
 *   <li>Süreç çökerse iş kaybolmaz: periyodik tarama yarım kalanları en fazla {@value #MAX_ATTEMPTS} kez yeniden dener</li>
 *   <li>Son durum ve {@code media.processed} olayı aynı transaction'da (outbox) yazılır</li>
 * </ul>
 */
@Service
public class ThumbnailService {

    static final int MAX_ATTEMPTS = 3;
    static final double STALE_SECONDS = 120;
    private static final Logger log = LoggerFactory.getLogger(ThumbnailService.class);
    private static final int THUMB_SIZE = 400;

    private final StorageService storage;
    private final MediaAssetRepository repository;
    private final OutboxWriter outbox;
    private final TransactionTemplate tx;

    public ThumbnailService(StorageService storage, MediaAssetRepository repository, OutboxWriter outbox,
                            TransactionTemplate tx) {
        this.storage = storage;
        this.repository = repository;
        this.outbox = outbox;
        this.tx = tx;
    }

    /** Yüklemeden hemen sonra; isteği bloklamaz (AsyncConfig'teki sınırlı havuz). */
    @Async("thumbnailExecutor")
    public void processAsync(UUID mediaAssetId) {
        Integer claimed = tx.execute(s -> repository.claim(mediaAssetId));
        if (claimed != null && claimed == 1) {
            process(mediaAssetId);
        }
    }

    @Scheduled(fixedDelay = 60_000, initialDelay = 30_000)
    public void recoverStuck() {
        List<UUID> reclaimed = tx.execute(s -> repository.reclaimStale(STALE_SECONDS, MAX_ATTEMPTS));
        if (reclaimed != null && !reclaimed.isEmpty()) {
            log.info("Yarım kalan {} medya işi yeniden deneniyor", reclaimed.size());
            reclaimed.forEach(this::process);
        }
        List<UUID> exhausted = repository.findExhausted(STALE_SECONDS, MAX_ATTEMPTS);
        exhausted.forEach(id -> finish(id, null, MediaAsset.ProcessingStatus.FAILED));
    }

    void process(UUID id) {
        MediaAsset asset = repository.findById(id).orElse(null);
        if (asset == null) {
            return;
        }
        try {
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
            finish(id, thumbnailKey, MediaAsset.ProcessingStatus.READY);
        } catch (Exception e) {
            // Geçici hata (MinIO kesintisi vb.) olabilir: durum PROCESSING kalır, tarama yeniden dener
            log.warn("Medya işleme denemesi başarısız: {} ({})", id, e.toString());
        }
    }

    private void finish(UUID id, String thumbnailKey, MediaAsset.ProcessingStatus status) {
        tx.executeWithoutResult(s -> repository.findById(id).ifPresent(asset -> {
            if (asset.getStatus() == MediaAsset.ProcessingStatus.READY
                    || asset.getStatus() == MediaAsset.ProcessingStatus.FAILED) {
                return; // zaten sonuçlanmış (yinelenen iş)
            }
            if (thumbnailKey != null) {
                asset.setThumbnailKey(thumbnailKey);
            }
            asset.setStatus(status);
            var event = new MediaProcessedEvent(UUID.randomUUID(), asset.getId(), asset.getOwnerId(),
                    status.name(), Instant.now());
            outbox.append("media.processed", asset.getId().toString(), "mediaProcessed", event.eventId(), event);
        }));
    }
}
