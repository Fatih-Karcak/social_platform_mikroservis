package com.socialplatform.feed_service.event;

import com.socialplatform.common.outbox.OutboxWriter;
import org.springframework.stereotype.Component;

/** Akış olaylarını transactional outbox'a yazar; gönderi bazında anahtarlanır (gönderi olayları sıralı). */
@Component
public class FeedEventOutbox {

    private final OutboxWriter outbox;

    public FeedEventOutbox(OutboxWriter outbox) {
        this.outbox = outbox;
    }

    public void postCreated(FeedEvents.PostCreatedEvent e) {
        outbox.append("post.created", e.postId().toString(), "postCreated", e.eventId(), e);
    }

    public void postLiked(FeedEvents.PostLikedEvent e) {
        outbox.append("post.liked", e.postId().toString(), "postLiked", e.eventId(), e);
    }

    public void postCommented(FeedEvents.PostCommentedEvent e) {
        outbox.append("post.commented", e.postId().toString(), "postCommented", e.eventId(), e);
    }
}
