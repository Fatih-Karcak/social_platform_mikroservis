package com.socialplatform.common.security;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

public class RedisTokenRevocationStore implements TokenRevocationStore {

    private static final Logger log = LoggerFactory.getLogger(RedisTokenRevocationStore.class);
    private final StringRedisTemplate redis;

    public RedisTokenRevocationStore(StringRedisTemplate redis) {
        this.redis = redis;
    }

    @Override
    public void revokeAllIssuedBefore(UUID userId, Instant instant, Duration retention) {
        redis.opsForValue().set(TokenRevocationStore.key(userId),
                Long.toString(TokenRevocationStore.cutoffEpochSecond(instant)), retention);
    }

    /**
     * Redis'e ulaşılamazsa güvenli tarafta kalınır mı? Burada "fail-open" tercih edildi: iptal kaydı ek bir
     * savunma katmanıdır, token imzası/süresi yine doğrulanır; Redis kesintisi tüm mesajlaşmayı durdurmamalı.
     */
    @Override
    public boolean isRevoked(AuthenticatedUser user) {
        try {
            String cutoff = redis.opsForValue().get(TokenRevocationStore.key(user.id()));
            return cutoff != null && user.issuedAt().getEpochSecond() < Long.parseLong(cutoff);
        } catch (RuntimeException e) {
            log.warn("Token iptal kaydı okunamadı (fail-open): {}", e.toString());
            return false;
        }
    }
}
