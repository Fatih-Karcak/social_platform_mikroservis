package com.socialplatform.feed_service.event;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

@Component
public class FeedEventPublisher {

    private static final Logger log=LoggerFactory.getLogger(FeedEventPublisher.class);
    private final KafkaTemplate<String, Object> kafkaTemplate;

    public FeedEventPublisher(KafkaTemplate<String,Object> kafkaTemplate){
     this.kafkaTemplate=kafkaTemplate;
    }
    public void publishPostCreated(PostCreatedEvent event) {
        send("post.created", event.postId().toString(), event);
    }
    public void publishPostLiked(PostLikedEvent event) {
        send("post.liked", event.postId().toString(), event);
    }

    public void publishPostCommented(PostCommentedEvent event) {
        send("post.commented", event.postId().toString(), event);
    }

    private void send(String topic, String key, Object event) {
        kafkaTemplate.send(topic, key, event).whenComplete((result, ex) -> {
            if (ex != null) {
                log.error("{} yayınlanamadı, key={}", topic, key, ex);
            } else {
                log.info("{} yayınlandı, key={}", topic, key);
            }
        });
    }






}
