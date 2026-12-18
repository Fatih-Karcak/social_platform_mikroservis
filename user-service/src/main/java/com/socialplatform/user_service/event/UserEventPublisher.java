package com.socialplatform.user_service.event;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Domain event'leri yalnızca DB transaction'ı başarıyla commit edildikten SONRA Kafka'ya gider.
 * Böylece rollback olan bir işlem için "hayalet" event yayınlanmaz.
 * (Tam garanti için sonraki adım: transactional outbox tablosu + Debezium/poller.)
 */
@Component
public class UserEventPublisher {

    private static final Logger log = LoggerFactory.getLogger(UserEventPublisher.class);

    private final KafkaTemplate<String, Object> kafkaTemplate;

    public UserEventPublisher(KafkaTemplate<String, Object> kafkaTemplate) {
        this.kafkaTemplate = kafkaTemplate;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void on(UserEvents.UserRegisteredEvent e) {
        send("user.registered", e.userId().toString(), e);
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void on(UserEvents.UserFollowedEvent e) {
        send("user.followed", e.followeeId().toString(), e);
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void on(UserEvents.UserUnfollowedEvent e) {
        send("user.unfollowed", e.followeeId().toString(), e);
    }

    private void send(String topic, String key, Object event) {
        kafkaTemplate.send(topic, key, event).whenComplete((result, ex) -> {
            if (ex != null) {
                log.error("{} yayınlanamadı, key={}", topic, key, ex);
            } else {
                log.debug("{} yayınlandı, key={}, offset={}", topic, key, result.getRecordMetadata().offset());
            }
        });
    }
}
