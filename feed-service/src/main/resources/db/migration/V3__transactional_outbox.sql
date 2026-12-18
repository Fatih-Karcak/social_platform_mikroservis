-- Transactional outbox: olaylar iş verisiyle aynı transaction'da yazılır, relay Kafka'ya aktarır.
CREATE TABLE outbox_events (
    id           BIGSERIAL PRIMARY KEY,
    event_id     UUID         NOT NULL UNIQUE,
    topic        VARCHAR(200) NOT NULL,
    event_key    VARCHAR(200) NOT NULL,
    event_type   VARCHAR(100) NOT NULL,
    payload      TEXT         NOT NULL,
    created_at   TIMESTAMPTZ  NOT NULL DEFAULT now(),
    published_at TIMESTAMPTZ,
    attempts     INT          NOT NULL DEFAULT 0,
    last_error   TEXT
);
-- Yalnızca bekleyen kayıtlar indekslenir: relay sorgusu tablo büyüse de sabit maliyetli kalır
CREATE INDEX idx_outbox_pending ON outbox_events (id) WHERE published_at IS NULL;
CREATE INDEX idx_outbox_published_at ON outbox_events (published_at) WHERE published_at IS NOT NULL;
