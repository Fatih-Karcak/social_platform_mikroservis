package com.socialplatform.notification_service.it;

import com.socialplatform.common.security.JwtIssuer;
import com.socialplatform.notification_service.document.Notification;
import com.socialplatform.notification_service.document.Notification.NotificationType;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.messaging.converter.StringMessageConverter;
import org.springframework.messaging.simp.stomp.StompFrameHandler;
import org.springframework.messaging.simp.stomp.StompHeaders;
import org.springframework.messaging.simp.stomp.StompSession;
import org.springframework.messaging.simp.stomp.StompSessionHandlerAdapter;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.socket.WebSocketHttpHeaders;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.messaging.WebSocketStompClient;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.mongodb.MongoDBContainer;

import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.spec.ECGenParameterSpec;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * Gerçek Kafka + Mongo + Redis ile uçtan uca bildirim akışı: olay → kalıcı bildirim → WebSocket.
 * Olaylar, üretici servislerin outbox relay'iyle aynı biçimde (JSON metin + {@code __TypeId__} takma adı) gönderilir.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "websocket.allowed-origins=http://localhost")
class NotificationFlowIT {

    static final MongoDBContainer MONGO = new MongoDBContainer("mongo:8.0");
    @SuppressWarnings("resource")
    static final GenericContainer<?> REDIS = new GenericContainer<>("redis:7.4-alpine").withExposedPorts(6379);
    static final KafkaContainer KAFKA = new KafkaContainer("apache/kafka:4.0.0");
    static final KeyPair KEYS = keyPair();
    static final JwtIssuer ISSUER = new JwtIssuer(KEYS.getPrivate(), KEYS.getPublic(), 900, Clock.systemUTC());
    static KafkaProducer<String, String> producer;

    static {
        MONGO.start();
        REDIS.start();
        KAFKA.start();
        producer = new KafkaProducer<>(Map.of(
                ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers(),
                ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class,
                ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class));
    }

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("app.mongodb.uri", () -> MONGO.getReplicaSetUrl("social_platform_notifications"));
        registry.add("spring.data.redis.host", REDIS::getHost);
        registry.add("spring.data.redis.port", () -> REDIS.getMappedPort(6379));
        registry.add("spring.kafka.bootstrap-servers", KAFKA::getBootstrapServers);
        registry.add("security.jwt.public-keys", () -> Base64.getEncoder().encodeToString(KEYS.getPublic().getEncoded()));
        registry.add("eureka.client.enabled", () -> "false");
    }

    @LocalServerPort int port;
    @Autowired MongoTemplate mongo;
    private final List<StompSession> sessions = new ArrayList<>();

    @AfterEach
    void close() {
        sessions.forEach(s -> { if (s.isConnected()) s.disconnect(); });
    }

    @AfterAll
    static void closeProducer() {
        producer.close();
    }

    private static void publish(String topic, String key, String type, String json) throws Exception {
        var record = new ProducerRecord<String, String>(topic, key, json);
        if (type != null) record.headers().add("__TypeId__", type.getBytes(StandardCharsets.UTF_8));
        producer.send(record).get(10, TimeUnit.SECONDS);
    }

    private static String postLiked(UUID eventId, UUID author, UUID liker) {
        return """
                {"eventId":"%s","postId":"%s","postAuthorId":"%s","likedByUserId":"%s","likedByUsername":"liker","occurredAt":"%s"}
                """.formatted(eventId, UUID.randomUUID(), author, liker, Instant.now());
    }

    private List<Notification> notificationsOf(UUID user) {
        return mongo.find(Query.query(Criteria.where("recipientId").is(user)), Notification.class);
    }

    private StompSession connect(UUID user) throws Exception {
        var client = new WebSocketStompClient(new StandardWebSocketClient());
        client.setMessageConverter(new StringMessageConverter() {
            {
                addSupportedMimeTypes(org.springframework.util.MimeTypeUtils.APPLICATION_JSON);
            }
        });
        var http = new WebSocketHttpHeaders();
        http.setOrigin("http://localhost");
        var stomp = new StompHeaders();
        stomp.add("Authorization", "Bearer " + ISSUER.issue(user, "u" + user.toString().substring(0, 6)));
        StompSession session = client.connectAsync("ws://localhost:" + port + "/ws/notifications", http, stomp,
                new StompSessionHandlerAdapter() {}).get(5, TimeUnit.SECONDS);
        sessions.add(session);
        return session;
    }

    private static BlockingQueue<String> subscribe(StompSession session, String destination) throws InterruptedException {
        BlockingQueue<String> queue = new LinkedBlockingQueue<>();
        session.subscribe(destination, new StompFrameHandler() {
            @Override public Type getPayloadType(StompHeaders headers) { return String.class; }
            @Override public void handleFrame(StompHeaders headers, Object payload) { queue.add((String) payload); }
        });
        Thread.sleep(300);
        return queue;
    }

    @Test
    void likeEventIsPersistedOnceAndPushedInRealTimeEvenWhenRedelivered() throws Exception {
        UUID author = UUID.randomUUID();
        var inbox = subscribe(connect(author), "/user/queue/notifications");
        UUID eventId = UUID.randomUUID();
        String payload = postLiked(eventId, author, UUID.randomUUID());

        publish("post.liked", author.toString(), "postLiked", payload);
        publish("post.liked", author.toString(), "postLiked", payload); // at-least-once yeniden teslim

        assertThat(inbox.poll(15, TimeUnit.SECONDS)).contains("POST_LIKED").contains("liker");
        await().during(Duration.ofSeconds(2)).atMost(Duration.ofSeconds(10))
                .untilAsserted(() -> assertThat(notificationsOf(author)).hasSize(1));
        assertThat(inbox.poll(1, TimeUnit.SECONDS)).as("ikinci teslim tekrar push edilmez").isNull();
    }

    @Test
    void followTopicCreatesFollowerNotificationAndIgnoresUnfollow() throws Exception {
        UUID followee = UUID.randomUUID();
        UUID follower = UUID.randomUUID();
        publish("user.follows", followee.toString(), "userFollowed", """
                {"eventId":"%s","followerId":"%s","followerUsername":"ayse","followeeId":"%s","occurredAt":"%s"}
                """.formatted(UUID.randomUUID(), follower, followee, Instant.now()));
        publish("user.follows", followee.toString(), "userUnfollowed", """
                {"eventId":"%s","followerId":"%s","followeeId":"%s","occurredAt":"%s"}
                """.formatted(UUID.randomUUID(), follower, followee, Instant.now()));

        await().atMost(Duration.ofSeconds(20)).untilAsserted(() -> assertThat(notificationsOf(followee))
                .singleElement().extracting(Notification::getType).isEqualTo(NotificationType.NEW_FOLLOWER));
        await().during(Duration.ofSeconds(2)).atMost(Duration.ofSeconds(5))
                .untilAsserted(() -> assertThat(notificationsOf(followee)).hasSize(1));
    }

    /** Önceden bozuk kayıt loglanıp atlanıyordu; artık DLT'de saklanır ve partition tıkanmaz. */
    @Test
    void poisonRecordGoesToDeadLetterTopicAndDoesNotBlockPartition() throws Exception {
        UUID author = UUID.randomUUID();
        publish("post.liked", author.toString(), "postLiked", "{bozuk json");
        publish("post.liked", author.toString(), "postLiked", postLiked(UUID.randomUUID(), author, UUID.randomUUID()));

        await().atMost(Duration.ofSeconds(30)).untilAsserted(() -> assertThat(notificationsOf(author)).hasSize(1));

        try (var consumer = new KafkaConsumer<String, String>(Map.of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers(),
                ConsumerConfig.GROUP_ID_CONFIG, "dlt-check-" + UUID.randomUUID(),
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest",
                ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class,
                ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class))) {
            consumer.subscribe(List.of("post.liked.DLT"));
            List<String> dead = new ArrayList<>();
            long deadline = System.currentTimeMillis() + 20_000;
            while (System.currentTimeMillis() < deadline && dead.stream().noneMatch(v -> v.contains("bozuk json"))) {
                consumer.poll(Duration.ofMillis(500)).forEach(r -> dead.add(r.value()));
            }
            assertThat(dead).anyMatch(v -> v.contains("bozuk json"));
        }
    }

    /** Güvenlik regresyonu: başka kullanıcının bildirim kuyruğuna SEND ile sahte bildirim enjekte edilemez. */
    @Test
    void cannotInjectIntoOrSubscribeToAnotherUsersNotifications() throws Exception {
        UUID victim = UUID.randomUUID();
        UUID attacker = UUID.randomUUID();
        var victimInbox = subscribe(connect(victim), "/user/queue/notifications");
        // Sunucu yasak SEND/SUBSCRIBE'da ERROR çerçevesi gönderip bağlantıyı kapatır: her deneme ayrı oturumda
        connect(attacker).send("/user/" + victim + "/queue/notifications", "{\"message\":\"SAHTE\"}");
        var stolen = subscribe(connect(attacker), "/user/" + victim + "/queue/notifications");

        assertThat(victimInbox.poll(2, TimeUnit.SECONDS)).isNull();

        publish("post.liked", victim.toString(), "postLiked", postLiked(UUID.randomUUID(), victim, UUID.randomUUID()));
        assertThat(victimInbox.poll(15, TimeUnit.SECONDS)).contains("POST_LIKED");
        assertThat(stolen.poll(1, TimeUnit.SECONDS)).isNull();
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
