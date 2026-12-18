package com.socialplatform.feed_service.consumer;

import com.socialplatform.feed_service.event.FeedEvents;
import com.socialplatform.feed_service.repository.FollowEdgeRepository;
import org.springframework.kafka.annotation.KafkaHandler;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * user-service'in takip olaylarından yerel projeksiyon üretir.
 * <p>Takip ve bırakma AYNI topic'te ve aynı anahtarla (takip edilen) gelir: Kafka bölüm içi sırayı korur.
 * Önceden iki ayrı topic vardı ve hızlı "takip et → bırak" sırası tersine işlenip kalıcı hayalet kenar
 * bırakabiliyordu. İşlemler idempotenttir (ON CONFLICT DO NOTHING / DELETE): tekrar teslim zararsız.
 */
@Component
@KafkaListener(topics = "user.follows")
public class FollowEventConsumer {

    private final FollowEdgeRepository repository;

    public FollowEventConsumer(FollowEdgeRepository repository) {
        this.repository = repository;
    }

    @KafkaHandler
    @Transactional
    public void onFollowed(FeedEvents.UserFollowedEvent event) {
        repository.insertIgnore(event.followerId(), event.followeeId());
    }

    @KafkaHandler
    @Transactional
    public void onUnfollowed(FeedEvents.UserUnfollowedEvent event) {
        repository.deleteEdge(event.followerId(), event.followeeId());
    }
}
