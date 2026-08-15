package com.socialplatform.notification_service.consumer;
import com.socialplatform.notification_service.document.Notification;
import com.socialplatform.notification_service.dto.event.*;
import com.socialplatform.notification_service.service.NotificationService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;


@Component
public class NotificationEventConsumer {
    private static final Logger log= LoggerFactory.getLogger(NotificationEventConsumer.class);
    private final NotificationService notificationService;

    public NotificationEventConsumer(NotificationService notificationService) {
        this.notificationService = notificationService;
    }

    @KafkaListener(topics = "user.registered",groupId = "notification-service")
    public void onUserRegistered(UserRegisteredEvent event){
    log.info("user.registered alındı: {}",event.userId());
    notificationService.createAndPush(new Notification(event.userId(),
            Notification.NotificationType.USER_WELCOME,
            "Aramıza hoş geldiniz,"+event.username()+"!",null,null));
    }
    @KafkaListener(topics = "post.liked",groupId = "notification-service")
    public void onPostLiked(PostLikedEvent event){
    // kullanıcı kendi postunu beğenirse bildirim gönderme
        if (event.postAuthorId().equals(event.likedByUserId())) return;
        log.info("post.liked alındı: postId={}",event.postId());
        notificationService.createAndPush(new Notification(
                event.postAuthorId(),
                Notification.NotificationType.POST_LIKED,
                event.likedByUsername()+" gönderini beğendi",
                event.likedByUsername(),
                event.postId().toString()
        ));
    }
    @KafkaListener(topics = "post.commented", groupId = "notification-service")
    public void onPostCommented(PostCommentedEvent event) {
        if (event.postAuthorId().equals(event.commentAuthorId())) return;

        log.info("post.commented alındı: postId={}", event.postId());
        notificationService.createAndPush(new Notification(
                event.postAuthorId(),
                Notification.NotificationType.POST_COMMENTED,
                event.commentAuthorUsername() + " yorum yaptı: " + event.commentPreview(),
                event.commentAuthorUsername(),
                event.postId().toString()
        ));
    }
    @KafkaListener(topics = "message.sent", groupId = "notification-service")
    public void onMessageSent(MessageSentEvent event) {
        log.info("message.sent alındı: messageId={}", event.messageId());
        for (var recipientId : event.recipientIds()) {
            notificationService.createAndPush(new Notification(
                    recipientId,
                    Notification.NotificationType.NEW_MESSAGE,
                    event.senderUsername() + ": " + event.contentPreview(),
                    event.senderUsername(),
                    event.conversationId()
            ));
        }


    }}
