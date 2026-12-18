package com.socialplatform.notification_service.security;

import java.security.Principal;
import java.util.UUID;

/** Doğrulanmış access token'dan çıkarılan kimlik. Controller'larda @AuthenticationPrincipal ile alınır. */
public record AuthenticatedUser(UUID id, String username) implements Principal {
    @Override
    public String getName() {
        return id.toString();
    }
}
