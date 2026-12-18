package com.socialplatform.messaging_service.it;

import com.socialplatform.common.security.JwtIssuer;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.mongodb.MongoDBContainer;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.spec.ECGenParameterSpec;
import java.time.Clock;
import java.util.Base64;

/** Gerçek Mongo + Redis + Kafka ile entegrasyon testleri için ortak kurulum (konteynerler test sınıfları arasında paylaşılır). */
public abstract class MessagingTestSupport {

    static final MongoDBContainer MONGO = new MongoDBContainer("mongo:8.0");
    @SuppressWarnings("resource")
    static final GenericContainer<?> REDIS = new GenericContainer<>("redis:7.4-alpine").withExposedPorts(6379);
    static final KafkaContainer KAFKA = new KafkaContainer("apache/kafka:4.0.0");
    static final KeyPair KEYS = keyPair();
    static final JwtIssuer ISSUER = new JwtIssuer(KEYS.getPrivate(), KEYS.getPublic(), 900, Clock.systemUTC());

    static {
        MONGO.start();
        REDIS.start();
        KAFKA.start();
    }

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("app.mongodb.uri", () -> MONGO.getReplicaSetUrl("social_platform_messaging"));
        registry.add("spring.data.redis.host", REDIS::getHost);
        registry.add("spring.data.redis.port", () -> REDIS.getMappedPort(6379));
        registry.add("spring.kafka.bootstrap-servers", KAFKA::getBootstrapServers);
        registry.add("security.jwt.public-keys", () -> Base64.getEncoder().encodeToString(KEYS.getPublic().getEncoded()));
        registry.add("eureka.client.enabled", () -> "false");
        registry.add("messaging.rate-limit.messages", () -> "1000");
        registry.add("messaging.relay.interval-ms", () -> "100");
        registry.add("realtime.revocation-check-interval", () -> "PT0S");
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
