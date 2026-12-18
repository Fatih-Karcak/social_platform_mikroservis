package com.socialplatform.feed_service.consumer;

import com.socialplatform.feed_service.event.FeedEvents;
import com.socialplatform.feed_service.repository.FollowEdgeRepository;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * user-service'in takip event'lerinden yerel projeksiyon üretir.
 * İşlemler doğası gereği idempotenttir (INSERT ... ON CONFLICT DO NOTHING / DELETE), tekrar teslim zararsızdır.
 */
@Component
public class FollowEventConsumer {

    private final FollowEdgeRepository repository;

    public FollowEventConsumer(FollowEdgeRepository repository) {
        this.repository = repository;
    }

    @KafkaListener(topics = "user.followed")
    @Transactional
    public void onFollowed(FeedEvents.UserFollowedEvent event) {
        repository.insertIgnore(event.followerId(), event.followeeId());
    }

    @KafkaListener(topics = "user.unfollowed")
    @Transactional
    public void onUnfollowed(FeedEvents.UserUnfollowedEvent event) {
        repository.deleteEdge(event.followerId(), event.followeeId());
    }
}
