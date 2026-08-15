package com.socialplatform.notification_service.service;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.socialplatform.notification_service.document.Notification;
import com.socialplatform.notification_service.repository.NotificationRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;
import java.util.UUID;
@Service
public class NotificationService {

    private final NotificationRepository notificationRepository;
    private final SimpMessagingTemplate messagingTemplate;
    private final ObjectMapper objectMapper; // Jackson dönüştürücüyü ekliyoruz

    // Constructor injection
    public NotificationService(NotificationRepository notificationRepository,
                               SimpMessagingTemplate messagingTemplate,
                               ObjectMapper objectMapper){
        this.notificationRepository = notificationRepository;
        this.messagingTemplate = messagingTemplate;
        this.objectMapper = objectMapper;
    }

  /*  public void createAndPush(Notification notification){
        Notification saved= notificationRepository.save(notification);
// kullanıcı o an bağlıysa anlık bildirim gider, değilse sadece db'de bekler
        messagingTemplate.convertAndSendToUser(notification.getRecipientId().toString(),"/queue/notifications",saved);

    }*/
  public void createAndPush(Notification notification) {
      Notification saved = notificationRepository.save(notification);

      // Principal artık doğru kuruluyor, bu yüzden convertAndSendToUser güvenle çalışır
      messagingTemplate.convertAndSendToUser(
              notification.getRecipientId().toString(), "/queue/notifications", saved);
  }

    public Page<Notification> getNotifications(UUID userId, Pageable pageable) {
        return notificationRepository.findByRecipientIdOrderByCreatedAtDesc(userId, pageable);
    }

    public long getUnreadCount(UUID userId) {
        return notificationRepository.countByRecipientIdAndReadFalse(userId);
    }

    public void markAsRead(String notificationId) {
        notificationRepository.findById(notificationId).ifPresent(n -> {
            n.markAsRead();
            notificationRepository.save(n);
        });
    }






}
