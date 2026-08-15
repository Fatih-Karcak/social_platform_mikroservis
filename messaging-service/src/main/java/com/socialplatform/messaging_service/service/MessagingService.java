package com.socialplatform.messaging_service.service;

import com.fasterxml.jackson.databind.ObjectMapper; // JSON çevirici
import com.socialplatform.messaging_service.document.ChatMessage;
import com.socialplatform.messaging_service.document.Conversation;
import com.socialplatform.messaging_service.dto.MessageResponse;
import com.socialplatform.messaging_service.dto.SendMessageRequest;
import com.socialplatform.messaging_service.event.MessageEventPublisher;
import com.socialplatform.messaging_service.event.MessageSentEvent;
import com.socialplatform.messaging_service.repository.ChatMessageRepository;
import com.socialplatform.messaging_service.repository.ConversationRepository;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable; // DOĞRU IMPORT BURADA
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
public class MessagingService {
    private final ChatMessageRepository chatMessageRepository;
    private final ConversationRepository conversationRepository;
    private final SimpMessagingTemplate messagingTemplate;
    private final MessageEventPublisher eventPublisher;
    private final ObjectMapper objectMapper; // ObjectMapper eklendi

    public MessagingService(ChatMessageRepository chatMessageRepository,
                            ConversationRepository conversationRepository,
                            SimpMessagingTemplate messagingTemplate,
                            MessageEventPublisher eventPublisher,
                            ObjectMapper objectMapper) { // Constructor'a eklendi
        this.chatMessageRepository = chatMessageRepository;
        this.conversationRepository = conversationRepository;
        this.messagingTemplate = messagingTemplate;
        this.eventPublisher = eventPublisher;
        this.objectMapper = objectMapper;
    }

    public MessageResponse sendMessage(UUID senderId, String senderUsername, SendMessageRequest request){
        Conversation conversation = conversationRepository.findById(request.conversationId())
                .orElseThrow(() -> new NoSuchElementException("Konuşma bulunamadı: " + request.conversationId()));

        if(!conversation.getParticipantIds().contains(senderId)){
            throw new SecurityException("Bu konuşmanın katılımcısı değilsiniz");
        }

        ChatMessage message = new ChatMessage(request.conversationId(), senderId, senderUsername, request.content());
        message = chatMessageRepository.save(message);

        conversation.setLastMessageAt(Instant.now());
        conversationRepository.save(conversation);

        MessageResponse response = toResponse(message);

        // Konuşmadaki diğer katılımcılara gerçek zamanlı ilet
        List<UUID> recipients = conversation.getParticipantIds().stream()
                .filter(id -> !id.equals(senderId))
                .collect(Collectors.toList());

        for(UUID recipientId : recipients){
            try {
                // Objeyi güvenli bir JSON metnine çevirip gönderiyoruz
                String jsonPayload = objectMapper.writeValueAsString(response);
                messagingTemplate.convertAndSendToUser(recipientId.toString(), "/queue/messages", jsonPayload);
            } catch (Exception e) {
                System.err.println("Mesaj JSON'a çevrilemedi: " + e.getMessage());
            }
        }

        // Notification service'in dinlemesi için event yayınla
      try {
          eventPublisher.publish(new MessageSentEvent(
                  message.getId(), message.getConversationId(), senderId, senderUsername,
                  recipients, truncate(request.content()), Instant.now()
          ));
      } catch (Exception e) {
          System.err.println("Kafka'ya bildirim olayı gönderilirken hata oluştu: " + e.getMessage());
      }


        return response;
    }

    public List<MessageResponse> getConversationHistory(String conversationId, int page, int size){
        Pageable pageable = PageRequest.of(page, size); // Tip dönüşümüne (cast) gerek kalmadı
        return chatMessageRepository.findByConversationIdOrderBySentAtDesc(conversationId, pageable)
                .stream().map(this::toResponse).collect(Collectors.toList());
    }

    private String truncate(String content){
        return content.length() > 100 ? content.substring(0, 100) + "..." : content;
    }

    private MessageResponse toResponse(ChatMessage m){
        return new MessageResponse(m.getId(), m.getConversationId(), m.getSenderId(),
                m.getSenderUsername(), m.getContent(), m.getSentAt());
    }
}
