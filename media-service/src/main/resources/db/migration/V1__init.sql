CREATE TABLE media_assets (
                              id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
                              owner_id UUID NOT NULL,
                              original_filename VARCHAR(255) NOT NULL,
                              bucket_key VARCHAR(500) NOT NULL UNIQUE,
                              thumbnail_key VARCHAR(500),
                              content_type VARCHAR(100) NOT NULL,
                              size_bytes BIGINT NOT NULL,
                              status VARCHAR(20) NOT NULL DEFAULT 'UPLOADED',
                              created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX idx_media_owner ON media_assets(owner_id);