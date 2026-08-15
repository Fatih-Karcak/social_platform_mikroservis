package com.socialplatform.messaging_service.repository;

import com.socialplatform.messaging_service.document.ChatMessage;
import org.springframework.data.mongodb.repository.MongoRepository;
import org.springframework.data.domain.Pageable;


import java.util.List;

public interface ChatMessageRepository extends MongoRepository<ChatMessage,String> {

    List<ChatMessage> findByConversationIdOrderBySentAtDesc(String conversationId, Pageable pageable);

}
