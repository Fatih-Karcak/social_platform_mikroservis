package com.socialplatform.notification_service.controller;

import com.socialplatform.notification_service.dto.NotificationResponse;
import com.socialplatform.notification_service.security.AuthenticatedUser;
import com.socialplatform.notification_service.service.NotificationService;
import org.springframework.data.web.PagedModel;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/** Kullanıcı kimliği her zaman doğrulanmış token'dan alınır, asla istek parametresinden değil. */
@RestController
@RequestMapping("/api/v1/notifications")
public class NotificationController {

    private final NotificationService service;

    public NotificationController(NotificationService service) {
        this.service = service;
    }

    @GetMapping
    public PagedModel<NotificationResponse> list(@AuthenticationPrincipal AuthenticatedUser user,
                                                 @RequestParam(defaultValue = "0") int page,
                                                 @RequestParam(defaultValue = "20") int size) {
        return new PagedModel<>(service.list(user.id(), page, size));
    }

    @GetMapping("/unread-count")
    public Map<String, Long> unreadCount(@AuthenticationPrincipal AuthenticatedUser user) {
        return Map.of("unreadCount", service.unreadCount(user.id()));
    }

    @PostMapping("/{id}/read")
    public ResponseEntity<Void> markAsRead(@PathVariable String id, @AuthenticationPrincipal AuthenticatedUser user) {
        return service.markAsRead(id, user.id())
                ? ResponseEntity.noContent().build()
                : ResponseEntity.notFound().build();
    }

    @PostMapping("/read-all")
    public Map<String, Long> markAllAsRead(@AuthenticationPrincipal AuthenticatedUser user) {
        return Map.of("updated", service.markAllAsRead(user.id()));
    }
}
