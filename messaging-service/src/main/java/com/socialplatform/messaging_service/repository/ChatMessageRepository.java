package com.socialplatform.messaging_service.repository;

import com.socialplatform.messaging_service.document.ChatMessage;
import org.bson.types.ObjectId;
import org.springframework.data.domain.Limit;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ChatMessageRepository extends MongoRepository<ChatMessage, String> {

    List<ChatMessage> findByConversationIdOrderByIdDesc(String conversationId, Limit limit);

    /** ObjectId zaman sıralıdır → "bu mesajdan öncekiler" cursor'ı. */
    List<ChatMessage> findByConversationIdAndIdLessThanOrderByIdDesc(String conversationId, ObjectId before, Limit limit);

    Optional<ChatMessage> findByConversationIdAndSenderIdAndClientMessageId(String conversationId, UUID senderId,
                                                                           String clientMessageId);

    long countByConversationIdAndSenderIdNotAndSentAtAfter(String conversationId, UUID senderId, Instant after);

    long countByConversationIdAndSenderIdNot(String conversationId, UUID senderId);
}
