package com.socialplatform.messaging_service.controller;


import com.socialplatform.messaging_service.dto.SendMessageRequest;
import com.socialplatform.messaging_service.service.MessagingService;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.stereotype.Controller;

import java.util.UUID;

@Controller
public class ChatWebSocketController {
    private final MessagingService messagingService;

    public ChatWebSocketController(MessagingService messagingService){
        this.messagingService= messagingService;
    }
        // istemci /app/chat.send'e mesaj gönderir (STOMP)
    @MessageMapping("/chat.send")
    public void sendMessage(SendMessageRequest request, SimpMessageHeaderAccessor headerAccessor){
        UUID userId= (UUID) headerAccessor.getSessionAttributes().get("userId");
        String username = (String) headerAccessor.getSessionAttributes().get("username");

        messagingService.sendMessage(userId, username, request);

    }






}
