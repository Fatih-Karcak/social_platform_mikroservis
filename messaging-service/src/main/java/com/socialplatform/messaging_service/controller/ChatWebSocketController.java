package com.socialplatform.messaging_service.controller;

import com.socialplatform.common.security.CurrentUser;
import com.socialplatform.messaging_service.dto.MessagingDtos.ErrorMessage;
import com.socialplatform.messaging_service.dto.MessagingDtos.ReceiptRequest;
import com.socialplatform.messaging_service.dto.MessagingDtos.SendMessageRequest;
import com.socialplatform.messaging_service.exception.MessagingExceptions;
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

    /** Hata, iyimser arayüzde ilgili mesajı "gönderilemedi" işaretleyebilmek için clientMessageId taşır. */
    static final class SendFailedException extends RuntimeException {
        final String clientMessageId;

        SendFailedException(String clientMessageId, RuntimeException cause) {
            super(cause);
            this.clientMessageId = clientMessageId;
        }
    }

    @MessageMapping("/chat.send")
    public void sendMessage(@Valid @Payload SendMessageRequest request, Principal principal) {
        try {
            messagingService.sendMessage(CurrentUser.of(principal), request.conversationId(), request.content(),
                    request.clientMessageId());
        } catch (RuntimeException e) {
            throw new SendFailedException(request.clientMessageId(), e);
        }
    }

    @MessageMapping("/chat.delivered")
    public void delivered(@Valid @Payload ReceiptRequest request, Principal principal) {
        messagingService.markDelivered(request.conversationId(), CurrentUser.of(principal).id(), request.seq());
    }

    @MessageMapping("/chat.read")
    public void read(@Valid @Payload ReceiptRequest request, Principal principal) {
        messagingService.markRead(request.conversationId(), CurrentUser.of(principal).id(), request.seq());
    }

    /** Hatalar yalnızca isteği yapan oturuma döner; iç ayrıntı sızdırılmaz. */
    @MessageExceptionHandler
    @SendToUser(destinations = "/queue/errors", broadcast = false)
    public ErrorMessage handle(Exception ex) {
        String clientMessageId = ex instanceof SendFailedException f ? f.clientMessageId : null;
        Throwable cause = ex instanceof SendFailedException && ex.getCause() != null ? ex.getCause() : ex;
        String msg = switch (cause) {
            case MessagingExceptions.NotFoundException e -> "Sohbet bulunamadı";
            case MessagingExceptions.BadRequestException e -> e.getMessage();
            case MessagingExceptions.RateLimitedException e -> e.getMessage();
            case MethodArgumentNotValidException e -> "Geçersiz mesaj";
            default -> {
                log.warn("WebSocket işlem hatası", cause);
                yield "Mesaj gönderilemedi";
            }
        };
        return new ErrorMessage(msg, clientMessageId);
    }
}
