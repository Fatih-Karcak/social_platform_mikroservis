package com.socialplatform.messaging_service.service;

import com.socialplatform.messaging_service.document.ChatMessage;
import com.socialplatform.messaging_service.document.Conversation;
import com.socialplatform.messaging_service.dto.MessagingDtos.ConversationResponse;
import com.socialplatform.messaging_service.dto.MessagingDtos.MessageResponse;
import com.socialplatform.messaging_service.event.MessageEventPublisher;
import com.socialplatform.messaging_service.event.MessageSentEvent;
import com.socialplatform.messaging_service.exception.MessagingExceptions.BadRequestException;
import com.socialplatform.messaging_service.exception.MessagingExceptions.ForbiddenException;
import com.socialplatform.messaging_service.exception.MessagingExceptions.NotFoundException;
import com.socialplatform.messaging_service.repository.ChatMessageRepository;
import com.socialplatform.messaging_service.repository.ConversationRepository;
import com.socialplatform.messaging_service.security.AuthenticatedUser;
import org.bson.types.ObjectId;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.Sort;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@Service
public class MessagingService {

    private static final Logger log = LoggerFactory.getLogger(MessagingService.class);
    public static final int MAX_PAGE = 100;
    public static final String USER_QUEUE = "/queue/messages";

    private final ChatMessageRepository messages;
    private final ConversationRepository conversations;
    private final SimpMessagingTemplate messagingTemplate;
    private final MessageEventPublisher eventPublisher;

    public MessagingService(ChatMessageRepository messages, ConversationRepository conversations,
                            SimpMessagingTemplate messagingTemplate, MessageEventPublisher eventPublisher) {
        this.messages = messages;
        this.conversations = conversations;
        this.messagingTemplate = messagingTemplate;
        this.eventPublisher = eventPublisher;
    }

    public MessageResponse sendMessage(AuthenticatedUser sender, String conversationId, String rawContent,
                                       String clientMessageId) {
        Conversation conversation = requireParticipant(conversationId, sender.id());
        String content = rawContent == null ? "" : rawContent.strip();
        if (content.isEmpty() || content.length() > 2000) {
            throw new BadRequestException("Mesaj 1-2000 karakter olmalı");
        }
        String clientId = clientMessageId == null || clientMessageId.isBlank() ? null : clientMessageId;

        // İdempotent yeniden gönderim: aynı clientMessageId ikinci kez gelirse mevcut mesaj döner
        if (clientId != null) {
            var existing = messages.findByConversationIdAndSenderIdAndClientMessageId(
                    conversationId, sender.id(), clientId);
            if (existing.isPresent()) {
                return toResponse(existing.get());
            }
        }

        ChatMessage message = messages.save(
                new ChatMessage(conversationId, sender.id(), sender.username(), content, clientId));
        updateConversation(conversation, message);

        MessageResponse response = toResponse(message);
        // Gönderen dahil tüm katılımcılara: kullanıcının diğer cihaz/sekmeleri de senkron kalır
        for (UUID participant : conversation.getParticipantIds()) {
            messagingTemplate.convertAndSendToUser(participant.toString(), USER_QUEUE, response);
        }

        List<UUID> recipients = conversation.getParticipantIds().stream()
                .filter(id -> !id.equals(sender.id())).toList();
        eventPublisher.publish(new MessageSentEvent(UUID.randomUUID(), message.getId(), conversationId,
                sender.id(), sender.username(), recipients, preview(content), Instant.now()));
        return response;
    }

    public List<MessageResponse> getHistory(String conversationId, UUID userId, String before, int limit) {
        requireParticipant(conversationId, userId);
        int size = Math.max(1, Math.min(limit, MAX_PAGE));
        List<ChatMessage> page;
        if (before == null || before.isBlank()) {
            page = messages.findByConversationIdOrderByIdDesc(conversationId, Limit.of(size));
        } else {
            if (!ObjectId.isValid(before)) {
                throw new BadRequestException("Geçersiz cursor");
            }
            page = messages.findByConversationIdAndIdLessThanOrderByIdDesc(
                    conversationId, new ObjectId(before), Limit.of(size));
        }
        return page.stream().map(MessagingService::toResponse).toList();
    }

    public List<ConversationResponse> listConversations(UUID userId) {
        return conversations.findByParticipantIdsContaining(userId,
                        Sort.by(Sort.Order.desc("lastMessageAt"), Sort.Order.desc("createdAt")), Limit.of(100))
                .stream().map(c -> toResponse(c, userId)).toList();
    }

    /** Get-or-create: iki kişi arasında tek bir DIRECT sohbet olur. */
    public ConversationResponse openDirect(UUID me, UUID other) {
        if (me.equals(other)) {
            throw new BadRequestException("Kendinizle sohbet başlatamazsınız");
        }
        String key = Conversation.directKey(me, other);
        Conversation conversation = conversations.findByDirectKey(key).orElseGet(() -> {
            try {
                return conversations.save(Conversation.direct(me, other));
            } catch (DuplicateKeyException race) {
                return conversations.findByDirectKey(key).orElseThrow();
            }
        });
        return toResponse(conversation, me);
    }

    public ConversationResponse createGroup(UUID creator, String name, Set<UUID> participantIds) {
        Set<UUID> all = new LinkedHashSet<>();
        all.add(creator);
        all.addAll(participantIds);
        if (all.size() < 3) {
            throw new BadRequestException("Grup en az 3 kişiden oluşmalı");
        }
        return toResponse(conversations.save(Conversation.group(name.strip(), all)), creator);
    }

    public void markRead(String conversationId, UUID userId) {
        for (int attempt = 0; attempt < 3; attempt++) {
            Conversation c = requireParticipant(conversationId, userId);
            c.markRead(userId, Instant.now());
            try {
                conversations.save(c);
                return;
            } catch (OptimisticLockingFailureException retry) {
                log.debug("markRead yarışı, tekrar deneniyor: {}", conversationId);
            }
        }
    }

    private void updateConversation(Conversation conversation, ChatMessage message) {
        Conversation current = conversation;
        for (int attempt = 0; attempt < 3; attempt++) {
            current.onMessage(message.getSentAt(), preview(message.getContent()));
            current.markRead(message.getSenderId(), message.getSentAt());
            try {
                conversations.save(current);
                return;
            } catch (OptimisticLockingFailureException retry) {
                current = conversations.findById(conversation.getId()).orElseThrow();
            }
        }
        log.warn("Sohbet özeti güncellenemedi: {}", conversation.getId());
    }

    /** Katılımcı değilse de "bulunamadı" denir: sohbetin varlığı sızdırılmaz. */
    Conversation requireParticipant(String conversationId, UUID userId) {
        Conversation c = conversations.findById(conversationId)
                .orElseThrow(() -> new NotFoundException("Sohbet bulunamadı"));
        if (!c.hasParticipant(userId)) {
            throw new ForbiddenException("Sohbet bulunamadı");
        }
        return c;
    }

    private ConversationResponse toResponse(Conversation c, UUID viewer) {
        Instant lastRead = c.getLastReadAt(viewer);
        long unread = c.getLastMessageAt() == null ? 0
                : lastRead == null ? messages.countByConversationIdAndSenderIdNot(c.getId(), viewer)
                : c.getLastMessageAt().isAfter(lastRead)
                ? messages.countByConversationIdAndSenderIdNotAndSentAtAfter(c.getId(), viewer, lastRead) : 0;
        return new ConversationResponse(c.getId(), c.getType().name(), c.getGroupName(), c.getParticipantIds(),
                c.getCreatedAt(), c.getLastMessageAt(), c.getLastMessagePreview(), unread);
    }

    static String preview(String content) {
        return content.length() > 100 ? content.substring(0, 100) + "…" : content;
    }

    static MessageResponse toResponse(ChatMessage m) {
        return new MessageResponse(m.getId(), m.getConversationId(), m.getSenderId(), m.getSenderUsername(),
                m.getContent(), m.getSentAt(), m.getClientMessageId());
    }
}
