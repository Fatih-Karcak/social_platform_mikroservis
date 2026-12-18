-- Arka plan işlemenin yeniden başlatmalara dayanıklı olması için: deneme sayısı ve durum zamanı
ALTER TABLE media_assets ADD COLUMN processing_attempts INT NOT NULL DEFAULT 0;
ALTER TABLE media_assets ADD COLUMN status_changed_at TIMESTAMPTZ NOT NULL DEFAULT now();
CREATE INDEX idx_media_unfinished ON media_assets (status_changed_at)
    WHERE status IN ('UPLOADED', 'PROCESSING');
