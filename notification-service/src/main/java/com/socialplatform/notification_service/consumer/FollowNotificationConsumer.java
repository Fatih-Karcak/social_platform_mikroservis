package com.socialplatform.notification_service.consumer;

import com.socialplatform.notification_service.document.Notification;
import com.socialplatform.notification_service.document.Notification.NotificationType;
import com.socialplatform.notification_service.dto.event.Events;
import com.socialplatform.notification_service.service.NotificationService;
import org.springframework.kafka.annotation.KafkaHandler;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * {@code user.follows} topic'i takip ve bırakma olaylarını birlikte taşır (sıra garantisi için).
 * Bildirim yalnızca takipte üretilir; bırakma bilinçli olarak sessizdir.
 */
@Component
@KafkaListener(topics = "user.follows")
public class FollowNotificationConsumer {

    private final NotificationService notificationService;

    public FollowNotificationConsumer(NotificationService notificationService) {
        this.notificationService = notificationService;
    }

    @KafkaHandler
    public void onFollowed(Events.UserFollowedEvent e) {
        notificationService.createAndPush(new Notification(e.followeeId(), NotificationType.NEW_FOLLOWER,
                e.followerUsername() + " seni takip etmeye başladı", e.followerUsername(), e.followerUsername(),
                NotificationEventConsumer.dedup(e.eventId(), e.followeeId())));
    }

    @KafkaHandler
    public void onUnfollowed(Events.UserUnfollowedEvent e) {
        // Bilinçli olarak bildirim yok (kullanıcıya "takipten çıktı" bildirimi gönderilmez).
    }
}
