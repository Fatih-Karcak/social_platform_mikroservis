package com.socialplatform.messaging_service.event;

import com.socialplatform.messaging_service.document.KnownUser;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.UUID;

/** {@code user.registered} (sıkıştırılmış topic) → yerel kullanıcı dizini. Upsert: tekrar teslim zararsız. */
@Component
public class UserDirectoryConsumer {

    public record UserRegisteredEvent(UUID eventId, UUID userId, String username, Instant occurredAt) {}

    private final MongoTemplate mongo;

    public UserDirectoryConsumer(MongoTemplate mongo) {
        this.mongo = mongo;
    }

    @KafkaListener(topics = "user.registered")
    public void onRegistered(UserRegisteredEvent event) {
        mongo.save(new KnownUser(event.userId(), event.username()));
    }
}
