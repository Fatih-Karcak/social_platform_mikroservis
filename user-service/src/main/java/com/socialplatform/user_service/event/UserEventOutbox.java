package com.socialplatform.user_service.event;

import com.socialplatform.common.outbox.OutboxWriter;
import org.springframework.stereotype.Component;

/**
 * Kullanıcı olaylarını transactional outbox'a yazar (çağıran @Transactional olmalı).
 * Takip ve bırakma olayları AYNI topic'e ("user.follows") ve takip EDİLEN kullanıcı anahtarıyla yazılır:
 * Kafka yalnızca bölüm içinde sıra garanti eder; ayrı topic'ler follow/unfollow sırasını bozabilirdi.
 */
@Component
public class UserEventOutbox {

    private final OutboxWriter outbox;

    public UserEventOutbox(OutboxWriter outbox) {
        this.outbox = outbox;
    }

    public void registered(UserEvents.UserRegisteredEvent e) {
        outbox.append("user.registered", e.userId().toString(), "userRegistered", e.eventId(), e);
    }

    public void followed(UserEvents.UserFollowedEvent e) {
        outbox.append("user.follows", e.followeeId().toString(), "userFollowed", e.eventId(), e);
    }

    public void unfollowed(UserEvents.UserUnfollowedEvent e) {
        outbox.append("user.follows", e.followeeId().toString(), "userUnfollowed", e.eventId(), e);
    }
}
