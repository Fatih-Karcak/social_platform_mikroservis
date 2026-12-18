package com.socialplatform.api_gateway.security;

import com.socialplatform.common.security.AuthenticatedUser;
import com.socialplatform.common.security.TokenRevocationStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.time.Duration;

/**
 * "Tüm cihazlardan çık" / refresh token hırsızlığı sonrası iptal edilen access token'ları reddeder.
 * Redis erişilemezse fail-open: imza ve süre doğrulaması yine yapılır, kesinti tüm trafiği durdurmaz.
 */
@Component
public class ReactiveTokenRevocationChecker {

    private static final Logger log = LoggerFactory.getLogger(ReactiveTokenRevocationChecker.class);
    private final ReactiveStringRedisTemplate redis;

    public ReactiveTokenRevocationChecker(ReactiveStringRedisTemplate redis) {
        this.redis = redis;
    }

    public Mono<Boolean> isRevoked(AuthenticatedUser user) {
        return redis.opsForValue().get(TokenRevocationStore.key(user.id()))
                .map(cutoff -> user.issuedAt().getEpochSecond() < Long.parseLong(cutoff))
                .defaultIfEmpty(false)
                .timeout(Duration.ofMillis(500))
                .onErrorResume(e -> {
                    log.warn("Token iptal kaydı okunamadı (fail-open): {}", e.toString());
                    return Mono.just(false);
                });
    }
}
