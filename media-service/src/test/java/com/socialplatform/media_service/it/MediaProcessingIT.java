package com.socialplatform.media_service.it;

import com.socialplatform.media_service.entity.MediaAsset;
import com.socialplatform.media_service.repository.MediaAssetRepository;
import com.socialplatform.media_service.service.MediaService;
import com.socialplatform.media_service.service.StorageService;
import com.socialplatform.media_service.service.ThumbnailService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.security.KeyPairGenerator;
import java.security.spec.ECGenParameterSpec;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/** Gerçek Postgres + MinIO + Kafka: küçük resim işleme, iş sahiplenme yarışı ve çökme sonrası kurtarma. */
@SpringBootTest
class MediaProcessingIT {

    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17-alpine");
    static final KafkaContainer KAFKA = new KafkaContainer("apache/kafka:4.0.0");
    @SuppressWarnings("resource")
    static final GenericContainer<?> MINIO = new GenericContainer<>(
            System.getProperty("it.minio.image", "pgsty/minio:RELEASE.2026-08-04T00-00-00Z"))
            .withCommand("server", "/data")
            .withEnv("MINIO_ROOT_USER", "it-access")
            .withEnv("MINIO_ROOT_PASSWORD", "it-secret-key-123")
            .withExposedPorts(9000)
            .waitingFor(Wait.forHttp("/minio/health/live").forPort(9000));

    static {
        POSTGRES.start();
        KAFKA.start();
        MINIO.start();
    }

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.kafka.bootstrap-servers", KAFKA::getBootstrapServers);
        registry.add("minio.endpoint", () -> "http://" + MINIO.getHost() + ":" + MINIO.getMappedPort(9000));
        registry.add("minio.access-key", () -> "it-access");
        registry.add("minio.secret-key", () -> "it-secret-key-123");
        registry.add("security.jwt.public-keys", MediaProcessingIT::publicKey);
        registry.add("eureka.client.enabled", () -> "false");
    }

    @Autowired MediaService media;
    @Autowired ThumbnailService thumbnails;
    @Autowired MediaAssetRepository repository;
    @Autowired StorageService storage;
    @Autowired JdbcTemplate jdbc;
    @Autowired TransactionTemplate tx;

    private static byte[] png(int w, int h) throws Exception {
        var image = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        for (int x = 0; x < w; x++) image.setRGB(x, x % h, 0x3366cc);
        var out = new ByteArrayOutputStream();
        ImageIO.write(image, "png", out);
        return out.toByteArray();
    }

    private MediaAsset.ProcessingStatus statusOf(UUID id) {
        return repository.findById(id).orElseThrow().getStatus();
    }

    private long outboxEvents(UUID id) {
        return jdbc.queryForObject("SELECT count(*) FROM outbox_events WHERE topic = 'media.processed' AND event_key = ?",
                Long.class, id.toString());
    }

    /** Yüklenen asıl dosya için kayıt oluşturur ama işlemeyi başlatmaz (çökmüş süreç simülasyonu). */
    private UUID storedButUnprocessed(String status, int attempts, int ageSeconds) throws Exception {
        String key = "uploads/" + UUID.randomUUID() + ".png";
        byte[] data = png(800, 600);
        storage.put(key, data, "image/png");
        UUID id = repository.save(new MediaAsset(UUID.randomUUID(), "x.png", key, "image/png", data.length)).getId();
        jdbc.update("UPDATE media_assets SET status = ?, processing_attempts = ?, "
                + "status_changed_at = now() - make_interval(secs => ?) WHERE id = ?", status, attempts, ageSeconds, id);
        return id;
    }

    @Test
    void uploadProducesThumbnailAndOneProcessedEvent() throws Exception {
        var file = new MockMultipartFile("file", "kedi.png", "image/png", png(1200, 900));
        UUID id = media.upload(UUID.randomUUID(), file).id();

        await().atMost(Duration.ofSeconds(20)).until(() -> statusOf(id) == MediaAsset.ProcessingStatus.READY);
        MediaAsset asset = repository.findById(id).orElseThrow();
        assertThat(storage.get(asset.getThumbnailKey())).isNotEmpty();
        assertThat(outboxEvents(id)).isEqualTo(1);
        await().atMost(Duration.ofSeconds(10)).until(() -> jdbc.queryForObject(
                "SELECT count(*) FROM outbox_events WHERE event_key = ? AND published_at IS NOT NULL",
                Long.class, id.toString()) == 1);
    }

    @Test
    void onlyOneWorkerCanClaimAnAsset() throws Exception {
        UUID id = storedButUnprocessed("UPLOADED", 0, 0);
        var pool = Executors.newFixedThreadPool(12);
        var start = new CountDownLatch(1);
        List<Future<Integer>> results = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            results.add(pool.submit(() -> { start.await(); return tx.execute(s -> repository.claim(id)); }));
        }
        start.countDown();
        int claimed = 0;
        for (var f : results) claimed += f.get(10, TimeUnit.SECONDS);
        pool.shutdown();
        assertThat(claimed).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT processing_attempts FROM media_assets WHERE id = ?", Integer.class, id))
                .isEqualTo(1);
    }

    /** Önceden süreç yeniden başlarsa işlenmeyi bekleyen medya sonsuza dek UPLOADED/PROCESSING kalıyordu. */
    @Test
    void recoveryFinishesStuckWorkAndFailsExhaustedWork() throws Exception {
        UUID neverStarted = storedButUnprocessed("UPLOADED", 0, 600);
        UUID crashedMidway = storedButUnprocessed("PROCESSING", 1, 600);
        UUID recentlyClaimed = storedButUnprocessed("PROCESSING", 1, 5);
        UUID exhausted = storedButUnprocessed("PROCESSING", 3, 600);

        thumbnails.recoverStuck();

        assertThat(statusOf(neverStarted)).isEqualTo(MediaAsset.ProcessingStatus.READY);
        assertThat(statusOf(crashedMidway)).isEqualTo(MediaAsset.ProcessingStatus.READY);
        assertThat(statusOf(recentlyClaimed)).as("başka bir işçi hâlâ çalışıyor olabilir")
                .isEqualTo(MediaAsset.ProcessingStatus.PROCESSING);
        assertThat(statusOf(exhausted)).isEqualTo(MediaAsset.ProcessingStatus.FAILED);
        assertThat(outboxEvents(exhausted)).isEqualTo(1);

        // Tekrar çalıştırmak sonuçlanmış işleri değiştirmez ve yeni olay üretmez
        thumbnails.recoverStuck();
        assertThat(outboxEvents(neverStarted)).isEqualTo(1);
        assertThat(outboxEvents(exhausted)).isEqualTo(1);
    }

    private static String publicKey() {
        try {
            var gen = KeyPairGenerator.getInstance("EC");
            gen.initialize(new ECGenParameterSpec("secp256r1"));
            return Base64.getEncoder().encodeToString(gen.generateKeyPair().getPublic().getEncoded());
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
