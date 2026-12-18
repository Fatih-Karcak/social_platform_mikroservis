package com.socialplatform.notification_service.dto;

import com.socialplatform.notification_service.document.Notification;

import java.time.Instant;

public record NotificationResponse(String id, String type, String message, String actorUsername,
                                   String referenceId, boolean read, Instant createdAt) {
    public static NotificationResponse from(Notification n) {
        return new NotificationResponse(n.getId(), n.getType().name(), n.getMessage(), n.getActorUsername(),
                n.getReferenceId(), n.isRead(), n.getCreatedAt());
    }
}
