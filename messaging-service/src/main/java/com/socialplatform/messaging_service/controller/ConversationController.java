package com.socialplatform.messaging_service.controller;

import com.socialplatform.messaging_service.dto.MessagingDtos.*;
import com.socialplatform.messaging_service.security.AuthenticatedUser;
import com.socialplatform.messaging_service.service.MessagingService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/conversations")
public class ConversationController {

    private final MessagingService messagingService;

    public ConversationController(MessagingService messagingService) {
        this.messagingService = messagingService;
    }

    @GetMapping
    public List<ConversationResponse> list(@AuthenticationPrincipal AuthenticatedUser user) {
        return messagingService.listConversations(user.id());
    }

    /** Oluşturan kişi her zaman katılımcıdır; başkaları adına sohbet açılamaz. */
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

    @GetMapping("/{conversationId}/messages")
    public List<MessageResponse> history(@PathVariable String conversationId,
                                         @RequestParam(required = false) String before,
                                         @RequestParam(defaultValue = "30") int limit,
                                         @AuthenticationPrincipal AuthenticatedUser user) {
        return messagingService.getHistory(conversationId, user.id(), before, limit);
    }

    /** WebSocket bağlantısı yokken (ör. kurumsal proxy) REST ile gönderim. */
    @PostMapping("/{conversationId}/messages")
    public ResponseEntity<MessageResponse> send(@PathVariable String conversationId,
                                                @Valid @RequestBody SendRestMessageRequest request,
                                                @AuthenticationPrincipal AuthenticatedUser user) {
        return ResponseEntity.status(HttpStatus.CREATED).body(
                messagingService.sendMessage(user, conversationId, request.content(), request.clientMessageId()));
    }

    @PostMapping("/{conversationId}/read")
    public ResponseEntity<Void> markRead(@PathVariable String conversationId,
                                         @AuthenticationPrincipal AuthenticatedUser user) {
        messagingService.markRead(conversationId, user.id());
        return ResponseEntity.noContent().build();
    }
}
