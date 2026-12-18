package com.socialplatform.messaging_service.service;

import com.socialplatform.messaging_service.document.ChatMessage;
import com.socialplatform.messaging_service.document.Conversation;
import com.socialplatform.messaging_service.event.MessageEventPublisher;
import com.socialplatform.messaging_service.event.MessageSentEvent;
import com.socialplatform.messaging_service.exception.MessagingExceptions;
import com.socialplatform.messaging_service.repository.ChatMessageRepository;
import com.socialplatform.messaging_service.repository.ConversationRepository;
import com.socialplatform.messaging_service.security.AuthenticatedUser;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class MessagingServiceTest {

    private final ChatMessageRepository messages = mock(ChatMessageRepository.class);
    private final ConversationRepository conversations = mock(ConversationRepository.class);
    private final SimpMessagingTemplate template = mock(SimpMessagingTemplate.class);
    private final MessageEventPublisher publisher = mock(MessageEventPublisher.class);
    private final MessagingService service = new MessagingService(messages, conversations, template, publisher);

    private final AuthenticatedUser alice = new AuthenticatedUser(UUID.randomUUID(), "alice");
    private final AuthenticatedUser bob = new AuthenticatedUser(UUID.randomUUID(), "bob");
    private final AuthenticatedUser mallory = new AuthenticatedUser(UUID.randomUUID(), "mallory");

    private Conversation conversation() {
        Conversation c = Conversation.direct(alice.id(), bob.id());
        ReflectionTestUtils.setField(c, "id", "c1");
        when(conversations.findById("c1")).thenReturn(Optional.of(c));
        return c;
    }

    @Test
    void nonParticipantCannotReadHistory() {
        conversation();
        assertThatThrownBy(() -> service.getHistory("c1", mallory.id(), null, 20))
                .isInstanceOf(MessagingExceptions.ForbiddenException.class);
    }

    @Test
    void nonParticipantCannotSend() {
        conversation();
        assertThatThrownBy(() -> service.sendMessage(mallory, "c1", "hi", null))
                .isInstanceOf(MessagingExceptions.ForbiddenException.class);
        verify(messages, never()).save(any());
    }

    @Test
    void sendDeliversToAllParticipantsAndPublishesEventForRecipientsOnly() {
        conversation();
        when(messages.save(any(ChatMessage.class))).thenAnswer(i -> {
            ChatMessage m = i.getArgument(0);
            ReflectionTestUtils.setField(m, "id", "m1");
            return m;
        });

        var response = service.sendMessage(alice, "c1", "  selam  ", "abc");

        assertThat(response.content()).isEqualTo("selam");
        verify(template).convertAndSendToUser(eq(alice.id().toString()), eq("/queue/messages"), any());
        verify(template).convertAndSendToUser(eq(bob.id().toString()), eq("/queue/messages"), any());
        ArgumentCaptor<MessageSentEvent> event = ArgumentCaptor.forClass(MessageSentEvent.class);
        verify(publisher).publish(event.capture());
        assertThat(event.getValue().recipientIds()).containsExactly(bob.id());
    }

    @Test
    void duplicateClientMessageIdIsIdempotent() {
        conversation();
        ChatMessage existing = new ChatMessage("c1", alice.id(), "alice", "selam", "abc");
        when(messages.findByConversationIdAndSenderIdAndClientMessageId("c1", alice.id(), "abc"))
                .thenReturn(Optional.of(existing));

        service.sendMessage(alice, "c1", "selam", "abc");

        verify(messages, never()).save(any());
        verifyNoInteractions(publisher);
    }

    @Test
    void rejectsBlankOrTooLongMessages() {
        conversation();
        assertThatThrownBy(() -> service.sendMessage(alice, "c1", "   ", null))
                .isInstanceOf(MessagingExceptions.BadRequestException.class);
        assertThatThrownBy(() -> service.sendMessage(alice, "c1", "x".repeat(2001), null))
                .isInstanceOf(MessagingExceptions.BadRequestException.class);
    }

    @Test
    void openDirectIsGetOrCreateAndSurvivesRace() {
        String key = Conversation.directKey(alice.id(), bob.id());
        Conversation created = Conversation.direct(alice.id(), bob.id());
        ReflectionTestUtils.setField(created, "id", "c9");
        when(conversations.findByDirectKey(key)).thenReturn(Optional.empty()).thenReturn(Optional.of(created));
        when(conversations.save(any())).thenThrow(new DuplicateKeyException("dup"));

        var result = service.openDirect(alice.id(), bob.id());

        assertThat(result.id()).isEqualTo("c9");
    }

    @Test
    void directKeyIsOrderIndependent() {
        assertThat(Conversation.directKey(alice.id(), bob.id())).isEqualTo(Conversation.directKey(bob.id(), alice.id()));
    }

    @Test
    void cannotOpenConversationWithSelf() {
        assertThatThrownBy(() -> service.openDirect(alice.id(), alice.id()))
                .isInstanceOf(MessagingExceptions.BadRequestException.class);
    }
}
