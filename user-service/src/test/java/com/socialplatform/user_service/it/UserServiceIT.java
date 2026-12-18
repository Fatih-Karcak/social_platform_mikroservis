package com.socialplatform.user_service.it;

import com.socialplatform.common.security.TokenRevocationStore;
import com.socialplatform.user_service.dto.RegisterRequest;
import com.socialplatform.user_service.exception.ConflictException;
import com.socialplatform.user_service.exception.InvalidTokenException;
import com.socialplatform.user_service.service.AuthService;
import com.socialplatform.user_service.service.UserService;
import org.apache.kafka.clients.admin.AdminClient;
import org.apache.kafka.clients.admin.AdminClientConfig;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.config.ConfigResource;
import org.apache.kafka.common.config.TopicConfig;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.spec.ECGenParameterSpec;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Predicate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

/** Gerçek Postgres + Kafka + Redis: outbox teslimi, eşzamanlılık ve token iptali. */
@SpringBootTest
class UserServiceIT {

    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17-alpine");
    @SuppressWarnings("resource")
    static final GenericContainer<?> REDIS = new GenericContainer<>("redis:7.4-alpine").withExposedPorts(6379);
    static final KafkaContainer KAFKA = new KafkaContainer("apache/kafka:4.0.0");
    static final KeyPair KEYS = keyPair();

    static {
        POSTGRES.start();
        REDIS.start();
        KAFKA.start();
    }

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.data.redis.host", REDIS::getHost);
        registry.add("spring.data.redis.port", () -> REDIS.getMappedPort(6379));
        registry.add("spring.kafka.bootstrap-servers", KAFKA::getBootstrapServers);
        registry.add("security.jwt.public-keys", () -> Base64.getEncoder().encodeToString(KEYS.getPublic().getEncoded()));
        registry.add("security.jwt.private-key", () -> Base64.getEncoder().encodeToString(KEYS.getPrivate().getEncoded()));
        registry.add("eureka.client.enabled", () -> "false");
    }

    @Autowired AuthService auth;
    @Autowired UserService users;
    @Autowired JdbcTemplate jdbc;
    @Autowired StringRedisTemplate redis;

    private static String uniqueName(String prefix) {
        return prefix + UUID.randomUUID().toString().replace("-", "").substring(0, 10);
    }

    private AuthService.AuthResult register(String username) {
        return auth.register(new RegisterRequest(username, username + "@example.com", "Passw0rd!", null));
    }

    private static <T> List<Future<T>> race(int threads, Callable<T> task) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<T>> futures = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            futures.add(pool.submit(() -> {
                start.await();
                return task.call();
            }));
        }
        start.countDown();
        pool.shutdown();
        return futures;
    }

    private static List<ConsumerRecord<String, String>> consume(String topic, Predicate<List<ConsumerRecord<String, String>>> done) {
        try (var consumer = new KafkaConsumer<String, String>(Map.of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers(),
                ConsumerConfig.GROUP_ID_CONFIG, "it-" + UUID.randomUUID(),
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest",
                ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class,
                ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class))) {
            consumer.subscribe(List.of(topic));
            List<ConsumerRecord<String, String>> records = new ArrayList<>();
            long deadline = System.currentTimeMillis() + 20_000;
            while (System.currentTimeMillis() < deadline && !done.test(records)) {
                consumer.poll(Duration.ofMillis(300)).forEach(records::add);
            }
            return records;
        }
    }

    private static String header(ConsumerRecord<String, String> record, String name) {
        var h = record.headers().lastHeader(name);
        return h == null ? null : new String(h.value(), StandardCharsets.UTF_8);
    }

    @Test
    void registrationIsDeliveredToKafkaThroughOutboxOnCompactedTopic() throws Exception {
        String name = uniqueName("reg");
        UUID userId = register(name).response().user().id();

        var records = consume("user.registered", rs -> rs.stream().anyMatch(r -> r.key().equals(userId.toString())));
        var record = records.stream().filter(r -> r.key().equals(userId.toString())).findFirst().orElseThrow();
        assertThat(header(record, "__TypeId__")).isEqualTo("userRegistered");
        assertThat(record.value()).contains(name).doesNotContain("@example.com"); // e-posta olaya konmaz
        assertThat(record.value()).contains(header(record, "eventId"));

        await().atMost(Duration.ofSeconds(5)).until(() -> jdbc.queryForObject(
                "SELECT count(*) FROM outbox_events WHERE event_key = ? AND published_at IS NULL", Long.class,
                userId.toString()) == 0);

        try (var admin = AdminClient.create(Map.of(AdminClientConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers()))) {
            var resource = new ConfigResource(ConfigResource.Type.TOPIC, "user.registered");
            var config = admin.describeConfigs(List.of(resource)).all().get().get(resource);
            assertThat(config.get(TopicConfig.CLEANUP_POLICY_CONFIG).value()).isEqualTo(TopicConfig.CLEANUP_POLICY_COMPACT);
        }
    }

    /** Önceden kontrol-sonra-ekle yarışı PK ihlaliyle 500 ve çift "takip edildi" olayı üretebiliyordu. */
    @Test
    void concurrentFollowsCreateOneEdgeAndOneEvent() throws Exception {
        UUID follower = register(uniqueName("f")).response().user().id();
        String targetName = uniqueName("t");
        UUID target = register(targetName).response().user().id();

        for (var f : race(16, () -> { users.follow(follower, "follower", targetName); return null; })) {
            f.get(); // hiçbir çağrı hata vermez
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM follows WHERE follower_id = ? AND followee_id = ?",
                Long.class, follower, target)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM outbox_events WHERE topic = 'user.follows' AND event_key = ?",
                Long.class, target.toString())).isEqualTo(1);
    }

    /** Takip/bırakma aynı topic ve anahtarla gider: tüketici sırayı korunmuş görür. */
    @Test
    void followUnfollowSequenceKeepsOrderOnOnePartition() {
        UUID follower = register(uniqueName("o")).response().user().id();
        String targetName = uniqueName("p");
        UUID target = register(targetName).response().user().id();

        users.follow(follower, "o", targetName);
        users.unfollow(follower, targetName);
        users.follow(follower, "o", targetName);

        var records = consume("user.follows",
                rs -> rs.stream().filter(r -> r.key().equals(target.toString())).count() >= 3)
                .stream().filter(r -> r.key().equals(target.toString())).toList();
        assertThat(records).extracting(r -> header(r, "__TypeId__"))
                .containsExactly("userFollowed", "userUnfollowed", "userFollowed");
        assertThat(records).extracting(ConsumerRecord::partition).containsOnly(records.getFirst().partition());
    }

    @Test
    void concurrentRegistrationWithSameUsernameCreatesOneAccount() throws Exception {
        String name = uniqueName("dup");
        int ok = 0;
        for (var f : race(8, () -> register(name))) {
            try {
                f.get();
                ok++;
            } catch (java.util.concurrent.ExecutionException e) {
                assertThat(e.getCause()).isInstanceOfAny(ConflictException.class, DataIntegrityViolationException.class);
            }
        }
        assertThat(ok).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM users WHERE lower(username) = lower(?)", Long.class, name)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM outbox_events WHERE topic = 'user.registered' AND payload LIKE ?",
                Long.class, "%\"" + name + "\"%")).isEqualTo(1);
    }

    /** Çalınan refresh token tekrar kullanılınca aile iptal edilir VE access token'lar Redis'te geçersizleşir. */
    @Test
    void refreshTokenReuseRevokesFamilyAndAccessTokens() {
        var first = register(uniqueName("r"));
        UUID userId = first.response().user().id();
        var second = auth.refresh(first.refreshToken());

        // Eşzamanlı sekmeler için tanınan kısa grace süresi geçmiş gibi: rotasyon zamanını geriye al
        jdbc.update("UPDATE refresh_tokens SET revoked_at = now() - interval '1 minute' WHERE user_id = ? AND rotated", userId);

        assertThatThrownBy(() -> auth.refresh(first.refreshToken())).isInstanceOf(InvalidTokenException.class);
        assertThat(redis.hasKey(TokenRevocationStore.key(userId))).isTrue();
        assertThatThrownBy(() -> auth.refresh(second.refreshToken())).isInstanceOf(InvalidTokenException.class);
    }

    @Test
    void logoutAllRevokesRefreshTokensAndAccessTokens() {
        var session = register(uniqueName("l"));
        UUID userId = session.response().user().id();

        auth.logoutAll(userId);

        assertThat(redis.hasKey(TokenRevocationStore.key(userId))).isTrue();
        assertThat(redis.getExpire(TokenRevocationStore.key(userId))).isPositive();
        assertThatThrownBy(() -> auth.refresh(session.refreshToken())).isInstanceOf(InvalidTokenException.class);
    }

    private static KeyPair keyPair() {
        try {
            var gen = KeyPairGenerator.getInstance("EC");
            gen.initialize(new ECGenParameterSpec("secp256r1"));
            return gen.generateKeyPair();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
