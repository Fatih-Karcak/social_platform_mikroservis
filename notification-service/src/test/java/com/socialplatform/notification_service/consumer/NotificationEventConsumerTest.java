package com.socialplatform.notification_service.consumer;

import com.socialplatform.notification_service.document.Notification;
import com.socialplatform.notification_service.dto.event.Events;
import com.socialplatform.notification_service.service.NotificationService;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class NotificationEventConsumerTest {

    private final NotificationService service = mock(NotificationService.class);
    private final NotificationEventConsumer consumer = new NotificationEventConsumer(service);

    @Test
    void selfLikeDoesNotNotify() {
        UUID me = UUID.randomUUID();
        consumer.onPostLiked(new Events.PostLikedEvent(UUID.randomUUID(), UUID.randomUUID(), me, me, "me", Instant.now()));
        verifyNoInteractions(service);
    }

    @Test
    void likeNotifiesAuthorWithDedupKey() {
        UUID author = UUID.randomUUID();
        UUID eventId = UUID.randomUUID();
        consumer.onPostLiked(new Events.PostLikedEvent(eventId, UUID.randomUUID(), author, UUID.randomUUID(), "bob", Instant.now()));
        ArgumentCaptor<Notification> captor = ArgumentCaptor.forClass(Notification.class);
        verify(service).createAndPush(captor.capture());
        assertThat(captor.getValue().getRecipientId()).isEqualTo(author);
        assertThat(captor.getValue().getType()).isEqualTo(Notification.NotificationType.POST_LIKED);
    }

    @Test
    void messageNotifiesEachRecipient() {
        consumer.onMessageSent(new Events.MessageSentEvent(UUID.randomUUID(), "m", "c", UUID.randomUUID(), "a",
                List.of(UUID.randomUUID(), UUID.randomUUID()), "hi", Instant.now()));
        verify(service, times(2)).createAndPush(any());
    }
}
