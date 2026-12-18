package com.socialplatform.feed_service.it;

import com.socialplatform.common.security.AuthenticatedUser;
import com.socialplatform.feed_service.dto.CreatePostRequest;
import com.socialplatform.feed_service.dto.PostResponse;
import com.socialplatform.feed_service.service.FeedService;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.nio.charset.StandardCharsets;
import java.security.KeyPairGenerator;
import java.security.spec.ECGenParameterSpec;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/** Gerçek Postgres + Kafka: eşzamanlı beğeniler, outbox teslimi ve takip projeksiyonunun sırası. */
@SpringBootTest
class FeedServiceIT {

    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17-alpine");
    static final KafkaContainer KAFKA = new KafkaContainer("apache/kafka:4.0.0");
    static KafkaProducer<String, String> producer;

    static {
        POSTGRES.start();
        KAFKA.start();
        producer = new KafkaProducer<>(Map.of(
                ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers(),
                ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class,
                ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class));
    }

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.kafka.bootstrap-servers", KAFKA::getBootstrapServers);
        registry.add("security.jwt.public-keys", FeedServiceIT::publicKey);
        registry.add("eureka.client.enabled", () -> "false");
    }

    @AfterAll
    static void closeProducer() {
        producer.close();
    }

    @Autowired FeedService feed;
    @Autowired JdbcTemplate jdbc;

    private static AuthenticatedUser user(String name) {
        return new AuthenticatedUser(UUID.randomUUID(), name);
    }

    private static void publish(String topic, String key, String type, String json) throws Exception {
        var record = new ProducerRecord<String, String>(topic, key, json);
        record.headers().add("__TypeId__", type.getBytes(StandardCharsets.UTF_8));
        producer.send(record).get(10, TimeUnit.SECONDS);
    }

    private static String followed(UUID follower, UUID followee) {
        return """
                {"eventId":"%s","followerId":"%s","followerUsername":"f","followeeId":"%s","occurredAt":"%s"}
                """.formatted(UUID.randomUUID(), follower, followee, Instant.now());
    }

    private static String unfollowed(UUID follower, UUID followee) {
        return """
                {"eventId":"%s","followerId":"%s","followeeId":"%s","occurredAt":"%s"}
                """.formatted(UUID.randomUUID(), follower, followee, Instant.now());
    }

    private boolean edgeExists(UUID follower, UUID followee) {
        return jdbc.queryForObject("SELECT count(*) FROM follow_edges WHERE follower_id = ? AND followee_id = ?",
                Long.class, follower, followee) == 1;
    }

    /** 20 farklı kullanıcı + aynı kullanıcının 10 tekrarı aynı anda beğenir: sayaç ve olay sayısı tam doğru. */
    @Test
    void concurrentLikesKeepCounterAndEventsExact() throws Exception {
        var author = user("author");
        UUID postId = feed.createPost(author, new CreatePostRequest("merhaba", null)).id();
        var repeater = user("repeater");
        List<AuthenticatedUser> likers = new ArrayList<>();
        for (int i = 0; i < 20; i++) likers.add(user("u" + i));
        for (int i = 0; i < 10; i++) likers.add(repeater);

        var pool = Executors.newFixedThreadPool(likers.size());
        var start = new CountDownLatch(1);
        List<Future<?>> futures = new ArrayList<>();
        for (var liker : likers) {
            futures.add(pool.submit(() -> { start.await(); feed.likePost(postId, liker); return null; }));
        }
        start.countDown();
        for (var f : futures) f.get(30, TimeUnit.SECONDS);
        pool.shutdown();

        PostResponse post = feed.getPost(postId, author.id());
        assertThat(post.likeCount()).isEqualTo(21);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM likes WHERE post_id = ?", Long.class, postId)).isEqualTo(21);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM outbox_events WHERE topic = 'post.liked' AND event_key = ?",
                Long.class, postId.toString())).isEqualTo(21);
    }

    @Test
    void createdPostIsRelayedToKafka() {
        var author = user("writer");
        UUID postId = feed.createPost(author, new CreatePostRequest("kafka'ya gider", null)).id();

        try (var consumer = new KafkaConsumer<String, String>(Map.of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers(),
                ConsumerConfig.GROUP_ID_CONFIG, "it-" + UUID.randomUUID(),
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest",
                ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class,
                ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class))) {
            consumer.subscribe(List.of("post.created"));
            List<ConsumerRecord<String, String>> seen = new ArrayList<>();
            long deadline = System.currentTimeMillis() + 20_000;
            while (System.currentTimeMillis() < deadline && seen.stream().noneMatch(r -> r.key().equals(postId.toString()))) {
                consumer.poll(Duration.ofMillis(300)).forEach(seen::add);
            }
            assertThat(seen).anyMatch(r -> r.key().equals(postId.toString()) && r.value().contains(author.id().toString()));
        }
    }

    /**
     * Takip → bırak → takip ve takip → bırak dizileri tek topic'ten sırayla işlenir; tekrar teslim zararsızdır.
     * Önceden iki ayrı topic vardı ve hızlı dizi tersine işlenip kalıcı hayalet kenar bırakabiliyordu.
     */
    @Test
    void followProjectionAppliesEventsInOrderAndIdempotently() throws Exception {
        UUID followee = UUID.randomUUID();
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        String key = followee.toString();
        String followA = followed(a, followee);
        publish("user.follows", key, "userFollowed", followA);
        publish("user.follows", key, "userFollowed", followA); // yeniden teslim
        publish("user.follows", key, "userUnfollowed", unfollowed(a, followee));
        publish("user.follows", key, "userFollowed", followed(a, followee));
        publish("user.follows", key, "userFollowed", followed(b, followee));
        publish("user.follows", key, "userUnfollowed", unfollowed(b, followee));
        UUID marker = UUID.randomUUID();
        publish("user.follows", key, "userFollowed", followed(marker, followee)); // işlendiğinde öncekiler de işlenmiştir

        await().atMost(Duration.ofSeconds(30)).until(() -> edgeExists(marker, followee));
        assertThat(edgeExists(a, followee)).isTrue();
        assertThat(edgeExists(b, followee)).isFalse();
    }

    @Test
    void followingTimelineUsesProjection() throws Exception {
        var author = user("celeb");
        UUID viewer = UUID.randomUUID();
        UUID postId = feed.createPost(author, new CreatePostRequest("takipçilere", null)).id();
        assertThat(feed.getTimeline(FeedService.Timeline.FOLLOWING, viewer, null, 20).items()).isEmpty();

        publish("user.follows", author.id().toString(), "userFollowed", followed(viewer, author.id()));
        await().atMost(Duration.ofSeconds(30)).until(() -> edgeExists(viewer, author.id()));

        assertThat(feed.getTimeline(FeedService.Timeline.FOLLOWING, viewer, null, 20).items())
                .extracting(PostResponse::id).containsExactly(postId);
    }

    /** Bozuk kayıt DLT'ye gider, arkasındaki geçerli olaylar işlenmeye devam eder. */
    @Test
    void poisonFollowEventIsDeadLetteredWithoutBlocking() throws Exception {
        UUID followee = UUID.randomUUID();
        UUID follower = UUID.randomUUID();
        publish("user.follows", followee.toString(), "userFollowed", "{\"followerId\": bozuk");
        publish("user.follows", followee.toString(), "userFollowed", followed(follower, followee));

        await().atMost(Duration.ofSeconds(30)).until(() -> edgeExists(follower, followee));

        try (var consumer = new KafkaConsumer<String, String>(Map.of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers(),
                ConsumerConfig.GROUP_ID_CONFIG, "dlt-" + UUID.randomUUID(),
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest",
                ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class,
                ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class))) {
            consumer.subscribe(List.of("user.follows.DLT"));
            List<String> dead = new ArrayList<>();
            long deadline = System.currentTimeMillis() + 20_000;
            while (System.currentTimeMillis() < deadline && dead.stream().noneMatch(v -> v.contains("bozuk"))) {
                consumer.poll(Duration.ofMillis(300)).forEach(r -> dead.add(r.value()));
            }
            assertThat(dead).anyMatch(v -> v.contains("bozuk"));
        }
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
