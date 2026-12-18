package com.socialplatform.notification_service.consumer;

import com.socialplatform.notification_service.document.Notification;
import com.socialplatform.notification_service.document.Notification.NotificationType;
import com.socialplatform.notification_service.dto.event.Events;
import com.socialplatform.notification_service.service.NotificationService;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * Bildirim üreten olaylar. Her bildirimin dedupKey'i (eventId + alıcı) benzersiz index'lidir:
 * Kafka'nın at-least-once teslimi aynı bildirimi iki kez oluşturamaz.
 * <p>{@code message.sent} artık bildirim üretmez: sohbet okunmamış sayıları messaging-service'te
 * tutulur ve her mesaj için ayrıca bir bildirim, aynı şeyi iki ayrı rozette saydırıyordu.
 */
@Component
public class NotificationEventConsumer {

    private final NotificationService notificationService;

    public NotificationEventConsumer(NotificationService notificationService) {
        this.notificationService = notificationService;
    }

    static String dedup(Object eventId, Object recipient) {
        return eventId == null ? null : eventId + ":" + recipient;
    }

    @KafkaListener(topics = "user.registered")
    public void onUserRegistered(Events.UserRegisteredEvent e) {
        notificationService.createAndPush(new Notification(e.userId(), NotificationType.USER_WELCOME,
                "Aramıza hoş geldin, " + e.username() + "!", null, null, dedup(e.eventId(), e.userId())));
    }

    @KafkaListener(topics = "post.liked")
    public void onPostLiked(Events.PostLikedEvent e) {
        if (e.postAuthorId().equals(e.likedByUserId())) {
            return; // kendi gönderisini beğenene bildirim gönderilmez
        }
        notificationService.createAndPush(new Notification(e.postAuthorId(), NotificationType.POST_LIKED,
                e.likedByUsername() + " gönderini beğendi", e.likedByUsername(), e.postId().toString(),
                dedup(e.eventId(), e.postAuthorId())));
    }

    @KafkaListener(topics = "post.commented")
    public void onPostCommented(Events.PostCommentedEvent e) {
        if (e.postAuthorId().equals(e.commentAuthorId())) {
            return;
        }
        notificationService.createAndPush(new Notification(e.postAuthorId(), NotificationType.POST_COMMENTED,
                e.commentAuthorUsername() + " yorum yaptı: " + e.commentPreview(), e.commentAuthorUsername(),
                e.postId().toString(), dedup(e.eventId(), e.postAuthorId())));
    }
}
