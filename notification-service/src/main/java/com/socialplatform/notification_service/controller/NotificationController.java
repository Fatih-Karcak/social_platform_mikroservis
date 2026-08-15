package com.socialplatform.notification_service.controller;
import com.socialplatform.notification_service.document.Notification;
import com.socialplatform.notification_service.service.NotificationService;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.web.bind.annotation.*;

import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/notifications")
public class NotificationController {

    private final NotificationService notificationService;

    public NotificationController(NotificationService notificationService){
        this.notificationService=notificationService;
    }
    @GetMapping
    public Page<Notification> getNotifications(
            @RequestParam UUID userId,@RequestParam(defaultValue = "0") int page,@RequestParam(defaultValue = "20") int size){
    return notificationService.getNotifications(userId, PageRequest.of(page,size));

    }
    @GetMapping("/unread-count")
    public Map<String,Long> getUnreadCount(@RequestParam UUID userId){
        return Map.of("unreadCount",notificationService.getUnreadCount(userId));
    }
    @PostMapping("/{id}/read")
    public void markAsRead(@PathVariable String id) {
        notificationService.markAsRead(id);
    }




}
