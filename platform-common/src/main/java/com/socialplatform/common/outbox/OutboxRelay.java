package com.socialplatform.common.outbox;

import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.header.internals.RecordHeader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/**
 * Outbox'taki yayınlanmamış olayları Kafka'ya aktarır (en az bir kez teslim; tüketiciler eventId ile idempotent).
 * <ul>
 *   <li><b>Tek aktif relay:</b> {@code pg_try_advisory_xact_lock} ile aynı anda yalnızca bir instance yayınlar.
 *       Böylece servis yatay ölçeklense bile aynı anahtarın olayları sırasıyla gider (SKIP LOCKED ile
 *       paralel relay'ler sırayı bozabilirdi).</li>
 *   <li>Batch içindeki gönderimler paralel yapılır, sonuçlar sırayla beklenir; ilk hatada yalnızca
 *       başarılı önek "yayınlandı" işaretlenir, gerisi bir sonraki turda tekrar denenir.</li>
 *   <li>Yayınlanmış kayıtlar saklama süresi sonunda temizlenir (denetim/yeniden oynatma penceresi).</li>
 * </ul>
 */
public class OutboxRelay {

    static final String TYPE_HEADER = "__TypeId__";
    private static final Logger log = LoggerFactory.getLogger(OutboxRelay.class);
    private static final long LOCK_KEY = 0x6f7574626f78L; // "outbox"

    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final KafkaTemplate<String, String> kafka;
    private final int batchSize;
    private final Duration retention;

    public OutboxRelay(JdbcTemplate jdbc, TransactionTemplate tx, KafkaTemplate<String, String> kafka,
                       int batchSize, Duration retention) {
        this.jdbc = jdbc;
        this.tx = tx;
        this.kafka = kafka;
        this.batchSize = batchSize;
        this.retention = retention;
    }

    record Row(long id, UUID eventId, String topic, String key, String type, String payload) {}

    @Scheduled(fixedDelayString = "${outbox.relay.interval-ms:250}", initialDelayString = "${outbox.relay.initial-delay-ms:2000}")
    public void relay() {
        // Birikmiş olay varsa beklemeden art arda batch'ler gönderilir
        for (int i = 0; i < 20; i++) {
            Integer published = tx.execute(status -> relayBatch());
            if (published == null || published < batchSize) {
                return;
            }
        }
    }

    /** @return yayınlanan olay sayısı (kilit alınamadıysa 0) */
    int relayBatch() {
        Boolean locked = jdbc.queryForObject("SELECT pg_try_advisory_xact_lock(?)", Boolean.class, LOCK_KEY);
        if (!Boolean.TRUE.equals(locked)) {
            return 0;
        }
        List<Row> rows = jdbc.query("""
                SELECT id, event_id, topic, event_key, event_type, payload FROM outbox_events
                WHERE published_at IS NULL ORDER BY id LIMIT ?
                """, (rs, n) -> new Row(rs.getLong(1), rs.getObject(2, UUID.class), rs.getString(3),
                rs.getString(4), rs.getString(5), rs.getString(6)), batchSize);
        if (rows.isEmpty()) {
            return 0;
        }
        List<CompletableFuture<SendResult<String, String>>> futures = new ArrayList<>(rows.size());
        for (Row row : rows) {
            var record = new ProducerRecord<>(row.topic(), row.key(), row.payload());
            record.headers().add(new RecordHeader(TYPE_HEADER, row.type().getBytes(StandardCharsets.UTF_8)));
            record.headers().add(new RecordHeader("eventId", row.eventId().toString().getBytes(StandardCharsets.UTF_8)));
            futures.add(kafka.send(record));
        }
        List<Long> done = new ArrayList<>(rows.size());
        for (int i = 0; i < rows.size(); i++) {
            Row row = rows.get(i);
            try {
                futures.get(i).get(15, TimeUnit.SECONDS);
                done.add(row.id());
            } catch (Exception e) {
                if (e instanceof InterruptedException) {
                    Thread.currentThread().interrupt();
                }
                log.warn("Outbox olayı yayınlanamadı, tekrar denenecek: id={} topic={} hata={}",
                        row.id(), row.topic(), e.toString());
                jdbc.update("UPDATE outbox_events SET attempts = attempts + 1, last_error = ? WHERE id = ?",
                        truncate(e.toString()), row.id());
                break; // sırayı korumak için kalanlar bir sonraki tura
            }
        }
        if (!done.isEmpty()) {
            jdbc.update("UPDATE outbox_events SET published_at = now() WHERE id = ANY(?)",
                    (Object) done.toArray(Long[]::new));
        }
        return done.size();
    }

    @Scheduled(fixedDelayString = "${outbox.cleanup.interval-ms:3600000}", initialDelay = 60_000)
    public void cleanup() {
        int deleted = jdbc.update("DELETE FROM outbox_events WHERE published_at < now() - make_interval(secs => ?)",
                (double) retention.toSeconds());
        if (deleted > 0) {
            log.info("Outbox temizliği: {} yayınlanmış kayıt silindi", deleted);
        }
    }

    /** İzleme için: yayınlanmayı bekleyen olay sayısı. */
    public long pendingCount() {
        Long n = jdbc.queryForObject("SELECT count(*) FROM outbox_events WHERE published_at IS NULL", Long.class);
        return n == null ? 0 : n;
    }

    private static String truncate(String s) {
        return s.length() > 1000 ? s.substring(0, 1000) : s;
    }
}
