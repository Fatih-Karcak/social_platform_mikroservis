package com.socialplatform.messaging_service.repository;

import com.socialplatform.messaging_service.document.Conversation;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;
import java.util.UUID;

public interface ConversationRepository extends MongoRepository<Conversation,String> {

    List<Conversation> findByParticipantIdsContaining(UUID userId);

}
