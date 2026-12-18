package com.socialplatform.feed_service.event;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/** Event'ler yalnızca transaction commit edildikten sonra yayınlanır (rollback'te hayalet event olmaz). */
@Component
public class FeedEventPublisher {

    private static final Logger log = LoggerFactory.getLogger(FeedEventPublisher.class);
    private final KafkaTemplate<String, Object> kafkaTemplate;

    public FeedEventPublisher(KafkaTemplate<String, Object> kafkaTemplate) {
        this.kafkaTemplate = kafkaTemplate;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void on(FeedEvents.PostCreatedEvent e) {
        send("post.created", e.postId().toString(), e);
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void on(FeedEvents.PostLikedEvent e) {
        send("post.liked", e.postId().toString(), e);
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void on(FeedEvents.PostCommentedEvent e) {
        send("post.commented", e.postId().toString(), e);
    }

    private void send(String topic, String key, Object event) {
        kafkaTemplate.send(topic, key, event).whenComplete((result, ex) -> {
            if (ex != null) {
                log.error("{} yayınlanamadı, key={}", topic, key, ex);
            } else {
                log.debug("{} yayınlandı, key={}", topic, key);
            }
        });
    }
}
