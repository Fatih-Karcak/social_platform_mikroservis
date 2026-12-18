package com.socialplatform.common.outbox;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import tools.jackson.databind.json.JsonMapper;

import java.util.UUID;

/**
 * Transactional outbox yazıcısı: olay, iş verisiyle AYNI veritabanı işleminde {@code outbox_events}
 * tablosuna yazılır. Ya ikisi birden kalıcı olur ya hiçbiri — "veri yazıldı ama olay kayboldu"
 * (commit sonrası süreç çökmesi, Kafka kesintisi) ve "olay gitti ama veri geri alındı" durumları imkânsızdır.
 * Yayınlama işini {@link OutboxRelay} üstlenir.
 */
public class OutboxWriter {

    private final JdbcTemplate jdbc;
    private final JsonMapper json;

    public OutboxWriter(JdbcTemplate jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    /**
     * @param type tüketicilerin {@code TYPE_MAPPINGS} ile eşlediği takma ad (ör. "postLiked")
     */
    public void append(String topic, String key, String type, UUID eventId, Object payload) {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            // Outbox'ın tüm anlamı iş verisiyle aynı transaction'da olmaktır; aksi bir programlama hatasıdır.
            throw new IllegalStateException("Outbox yazımı aktif bir transaction içinde yapılmalı");
        }
        jdbc.update("""
                INSERT INTO outbox_events (event_id, topic, event_key, event_type, payload)
                VALUES (?, ?, ?, ?, ?)
                """, eventId, topic, key, type, json.writeValueAsString(payload));
    }
}
