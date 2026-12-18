package com.socialplatform.messaging_service.controller;

import com.socialplatform.messaging_service.dto.MessagingDtos.ErrorMessage;
import com.socialplatform.messaging_service.exception.MessagingExceptions;
import com.socialplatform.messaging_service.dto.MessagingDtos.SendMessageRequest;
import com.socialplatform.messaging_service.security.StompAuthChannelInterceptor;
import com.socialplatform.messaging_service.service.MessagingService;
import jakarta.validation.Valid;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.messaging.handler.annotation.MessageExceptionHandler;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.messaging.handler.annotation.support.MethodArgumentNotValidException;
import org.springframework.messaging.simp.annotation.SendToUser;
import org.springframework.stereotype.Controller;

import java.security.Principal;

@Controller
public class ChatWebSocketController {

    private static final Logger log = LoggerFactory.getLogger(ChatWebSocketController.class);
    private final MessagingService messagingService;

    public ChatWebSocketController(MessagingService messagingService) {
        this.messagingService = messagingService;
    }

    /** İstemci {@code /app/chat.send}'e gönderir; sonuç {@code /user/queue/messages}'a düşer. */
    @MessageMapping("/chat.send")
    public void sendMessage(@Valid @Payload SendMessageRequest request, Principal principal) {
        messagingService.sendMessage(StompAuthChannelInterceptor.userOf(principal),
                request.conversationId(), request.content(), request.clientMessageId());
    }

    /** Hatalar yalnızca ilgili kullanıcıya döner (sessizce yutulmaz). */
    @MessageExceptionHandler
    @SendToUser(destinations = "/queue/errors", broadcast = false)
    public ErrorMessage handle(Exception ex) {
        log.debug("WebSocket mesaj hatası: {}", ex.toString());
        String msg = switch (ex) {
            case MessagingExceptions.NotFoundException e -> "Sohbet bulunamadı";
            case MessagingExceptions.ForbiddenException e -> "Sohbet bulunamadı";
            case MessagingExceptions.BadRequestException e -> e.getMessage();
            case MethodArgumentNotValidException e -> "Geçersiz mesaj";
            default -> "Mesaj gönderilemedi";
        };
        return new ErrorMessage(msg, null);
    }
}
