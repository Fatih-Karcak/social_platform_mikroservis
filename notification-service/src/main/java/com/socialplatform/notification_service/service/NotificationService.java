package com.socialplatform.notification_service.service;

import com.socialplatform.common.realtime.RealtimeFanout;
import com.socialplatform.notification_service.document.Notification;
import com.socialplatform.notification_service.dto.NotificationResponse;
import com.socialplatform.notification_service.repository.NotificationRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.UUID;

@Service
public class NotificationService {

    private static final Logger log = LoggerFactory.getLogger(NotificationService.class);
    public static final String USER_QUEUE = "/queue/notifications";
    private static final int MAX_PAGE = 50;

    private final NotificationRepository repository;
    private final RealtimeFanout realtime;
    private final MongoTemplate mongoTemplate;

    public NotificationService(NotificationRepository repository, RealtimeFanout realtime,
                               MongoTemplate mongoTemplate) {
        this.repository = repository;
        this.realtime = realtime;
        this.mongoTemplate = mongoTemplate;
    }

    /** Kaydeder ve kullanıcı bağlıysa (hangi instance'ta olursa olsun) anlık iletir. Aynı dedupKey ile ikinci çağrı sessizce yok sayılır. */
    public void createAndPush(Notification notification) {
        Notification saved;
        try {
            saved = repository.save(notification);
        } catch (DuplicateKeyException e) {
            log.debug("Mükerrer event yok sayıldı: {}", e.getMessage());
            return;
        }
        // Alıcı hangi instance'a bağlıysa oraya ulaşır (Redis pub/sub); bağlı değilse REST ile okur.
        realtime.sendToUsers(List.of(saved.getRecipientId()), USER_QUEUE, NotificationResponse.from(saved));
    }

    public Page<NotificationResponse> list(UUID userId, int page, int size) {
        int s = Math.max(1, Math.min(size, MAX_PAGE));
        return repository.findByRecipientIdOrderByCreatedAtDesc(userId, PageRequest.of(Math.max(0, page), s))
                .map(NotificationResponse::from);
    }

    public long unreadCount(UUID userId) {
        return repository.countByRecipientIdAndReadFalse(userId);
    }

    /** Yalnızca alıcının kendisi okundu işaretleyebilir (önceki sürümde herkes her bildirimi işaretleyebiliyordu). */
    public boolean markAsRead(String id, UUID userId) {
        var result = mongoTemplate.updateFirst(
                Query.query(Criteria.where("_id").is(id).and("recipientId").is(userId)),
                Update.update("read", true), Notification.class);
        return result.getMatchedCount() > 0;
    }

    public long markAllAsRead(UUID userId) {
        return mongoTemplate.updateMulti(
                Query.query(Criteria.where("recipientId").is(userId).and("read").is(false)),
                Update.update("read", true), Notification.class).getModifiedCount();
    }
}
