package com.socialplatform.messaging_service.controller;

import com.socialplatform.common.security.AuthenticatedUser;
import com.socialplatform.messaging_service.dto.MessagingDtos.ConversationPage;
import com.socialplatform.messaging_service.dto.MessagingDtos.ConversationResponse;
import com.socialplatform.messaging_service.dto.MessagingDtos.CreateDirectConversationRequest;
import com.socialplatform.messaging_service.dto.MessagingDtos.CreateGroupConversationRequest;
import com.socialplatform.messaging_service.dto.MessagingDtos.MessageResponse;
import com.socialplatform.messaging_service.dto.MessagingDtos.ReadRequest;
import com.socialplatform.messaging_service.dto.MessagingDtos.SendRestMessageRequest;
import com.socialplatform.messaging_service.service.MessagingService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** Tüm uçlarda kimlik yalnızca doğrulanmış JWT'den alınır; parametreyle başkası adına işlem yapılamaz. */
@RestController
@RequestMapping("/api/v1/conversations")
public class ConversationController {

    private final MessagingService messagingService;

    public ConversationController(MessagingService messagingService) {
        this.messagingService = messagingService;
    }

    @GetMapping
    public ConversationPage list(@RequestParam(required = false) String cursor,
                                 @RequestParam(defaultValue = "30") int limit,
                                 @AuthenticationPrincipal AuthenticatedUser user) {
        return messagingService.listConversations(user.id(), cursor, limit);
    }

    @GetMapping("/{conversationId}")
    public ConversationResponse get(@PathVariable String conversationId, @AuthenticationPrincipal AuthenticatedUser user) {
        return messagingService.getConversation(conversationId, user.id());
    }

    @PostMapping("/direct")
    public ConversationResponse openDirect(@Valid @RequestBody CreateDirectConversationRequest request,
                                           @AuthenticationPrincipal AuthenticatedUser user) {
        return messagingService.openDirect(user.id(), request.participantId());
    }

    @PostMapping("/group")
    public ResponseEntity<ConversationResponse> createGroup(@Valid @RequestBody CreateGroupConversationRequest request,
                                                            @AuthenticationPrincipal AuthenticatedUser user) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(messagingService.createGroup(user.id(), request.name(), request.participantIds()));
    }

    /** {@code before}: geriye kaydırma (yeniden eskiye); {@code after}: yeniden bağlanınca senkron (eskiden yeniye). */
    @GetMapping("/{conversationId}/messages")
    public List<MessageResponse> history(@PathVariable String conversationId,
                                         @RequestParam(required = false) Long before,
                                         @RequestParam(required = false) Long after,
                                         @RequestParam(defaultValue = "30") int limit,
                                         @AuthenticationPrincipal AuthenticatedUser user) {
        return messagingService.getHistory(conversationId, user.id(), before, after, limit);
    }

    /** WebSocket kullanılamadığında (ör. kurumsal proxy) REST ile gönderim; aynı idempotentlik ve kota. */
    @PostMapping("/{conversationId}/messages")
    public ResponseEntity<MessageResponse> send(@PathVariable String conversationId,
                                                @Valid @RequestBody SendRestMessageRequest request,
                                                @AuthenticationPrincipal AuthenticatedUser user) {
        return ResponseEntity.status(HttpStatus.CREATED).body(
                messagingService.sendMessage(user, conversationId, request.content(), request.clientMessageId()));
    }

    @PostMapping("/{conversationId}/read")
    public ResponseEntity<Void> markRead(@PathVariable String conversationId,
                                         @Valid @RequestBody(required = false) ReadRequest request,
                                         @AuthenticationPrincipal AuthenticatedUser user) {
        messagingService.markRead(conversationId, user.id(), request == null ? null : request.seq());
        return ResponseEntity.noContent().build();
    }
}
