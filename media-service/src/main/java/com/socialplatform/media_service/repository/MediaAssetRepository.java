package com.socialplatform.media_service.repository;

import com.socialplatform.media_service.entity.MediaAsset;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.UUID;

public interface MediaAssetRepository extends JpaRepository<MediaAsset, UUID> {

    /** İşi atomik olarak sahiplen: aynı varlığı iki instance/iş parçacığı aynı anda işlemez. */
    @Modifying
    @Query(value = """
            UPDATE media_assets SET status = 'PROCESSING', processing_attempts = processing_attempts + 1,
                   status_changed_at = now()
            WHERE id = :id AND status = 'UPLOADED'
            """, nativeQuery = true)
    int claim(@Param("id") UUID id);

    /**
     * Süreç çökmesi/yeniden başlatma nedeniyle yarım kalan işleri yeniden sahiplenir.
     * SKIP LOCKED: birden fazla instance aynı satırları almaz.
     */
    @Query(value = """
            UPDATE media_assets SET status = 'PROCESSING', processing_attempts = processing_attempts + 1,
                   status_changed_at = now()
            WHERE id IN (SELECT id FROM media_assets
                         WHERE status IN ('UPLOADED', 'PROCESSING') AND status_changed_at < now() - make_interval(secs => :staleSeconds)
                           AND processing_attempts < :maxAttempts
                         ORDER BY created_at LIMIT 20 FOR UPDATE SKIP LOCKED)
            RETURNING id
            """, nativeQuery = true)
    List<UUID> reclaimStale(@Param("staleSeconds") double staleSeconds, @Param("maxAttempts") int maxAttempts);

    @Query(value = """
            SELECT id FROM media_assets
            WHERE status IN ('UPLOADED', 'PROCESSING') AND processing_attempts >= :maxAttempts
              AND status_changed_at < now() - make_interval(secs => :staleSeconds)
            LIMIT 50
            """, nativeQuery = true)
    List<UUID> findExhausted(@Param("staleSeconds") double staleSeconds, @Param("maxAttempts") int maxAttempts);
}
