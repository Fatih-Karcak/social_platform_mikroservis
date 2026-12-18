package com.socialplatform.common.security;

import java.security.Principal;
import java.time.Instant;
import java.util.UUID;

/**
 * Doğrulanmış access token'dan çıkarılan kimlik. {@link #getName()} kullanıcı id'sidir; böylece
 * STOMP'ta {@code convertAndSendToUser(userId, ...)} doğru oturumlara gider.
 *
 * @param issuedAt  token'ın verildiği an (oturum iptal kontrolü için)
 * @param expiresAt token'ın sona erdiği an (uzun ömürlü WebSocket oturumlarında yeniden kontrol için)
 */
public record AuthenticatedUser(UUID id, String username, Instant issuedAt, Instant expiresAt) implements Principal {

    /** Test ve servis içi kullanım için: süre bilgisi olmayan kimlik. */
    public AuthenticatedUser(UUID id, String username) {
        this(id, username, Instant.EPOCH, Instant.MAX);
    }

    @Override
    public String getName() {
        return id.toString();
    }

    public boolean isExpired(Instant now) {
        return !now.isBefore(expiresAt);
    }
}
