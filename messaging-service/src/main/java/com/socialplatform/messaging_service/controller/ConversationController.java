package com.socialplatform.messaging_service.controller;

import com.socialplatform.messaging_service.document.Conversation;
import com.socialplatform.messaging_service.dto.MessageResponse;
import com.socialplatform.messaging_service.repository.ConversationRepository;
import com.socialplatform.messaging_service.service.MessagingService;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/conversations")
public class ConversationController {
    private final MessagingService  messagingService;
    private final ConversationRepository conversationRepository;

    public ConversationController(MessagingService messagingService,ConversationRepository conversationRepository){
        this.messagingService=messagingService;
        this.conversationRepository=conversationRepository;
    }
    @GetMapping("/{conversationId}/messages")
    public List<MessageResponse> getHistory(@PathVariable String conversationId,
                                            @RequestParam(defaultValue = "0") int page,
                                            @RequestParam(defaultValue = "20") int size
                                            ){
     return messagingService.getConversationHistory(conversationId,page,size);
    }
    @PostMapping
    public Conversation createConversation(@RequestBody List<UUID> participantIds) {
        // Yeni bir sohbet objesi oluşturuyoruz
        Conversation newConversation = new Conversation(participantIds, Conversation.ConversationType.DIRECT);

        // save() METODU ÇALIŞTIĞI AN MONGODB'DE "conversations" KOLEKSİYONU OLUŞACAKTIR
        return  conversationRepository.save(newConversation);
    }





}
