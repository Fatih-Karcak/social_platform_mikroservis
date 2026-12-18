package com.socialplatform.messaging_service.service;

import com.socialplatform.messaging_service.exception.MessagingExceptions.RateLimitedException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.util.UUID;

/**
 * Kullanıcı başına mesaj gönderim sınırı (küme çapında, Redis sabit pencere).
 * Gateway'deki HTTP rate limiter WebSocket frame'lerini GÖRMEZ: bu sınır olmadan tek bir bağlantıdan
 * saniyede binlerce mesaj gönderilebiliyordu (spam/DoS). REST ve STOMP gönderimleri aynı kotayı paylaşır.
 */
@Component
public class SendRateLimiter {

    private static final Logger log = LoggerFactory.getLogger(SendRateLimiter.class);

    private final StringRedisTemplate redis;
    private final Clock clock;
    private final int limit;
    private final Duration window;

    public SendRateLimiter(StringRedisTemplate redis, Clock clock,
                           @Value("${messaging.rate-limit.messages:30}") int limit,
                           @Value("${messaging.rate-limit.window:PT10S}") Duration window) {
        this.redis = redis;
        this.clock = clock;
        this.limit = limit;
        this.window = window;
    }

    public void check(UUID userId) {
        long bucket = clock.millis() / window.toMillis();
        String key = "rl:msg:" + userId + ":" + bucket;
        Long count;
        try {
            count = redis.opsForValue().increment(key);
            if (count != null && count == 1) {
                redis.expire(key, window.plusSeconds(5));
            }
        } catch (RuntimeException e) {
            log.warn("Mesaj hız sınırı uygulanamadı (fail-open): {}", e.toString());
            return;
        }
        if (count != null && count > limit) {
            throw new RateLimitedException();
        }
    }
}
