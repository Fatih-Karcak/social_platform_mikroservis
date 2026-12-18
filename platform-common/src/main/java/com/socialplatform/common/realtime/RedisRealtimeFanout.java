package com.socialplatform.common.realtime;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.connection.Message;
import org.springframework.data.redis.connection.MessageListener;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

/**
 * Redis pub/sub ile küme çapında dağıtım. Spring'in in-memory STOMP broker'ı yalnızca yerel oturumları bilir;
 * bu sınıf onu çok instance'lı kurulumda doğru çalışır hale getirir (harici STOMP broker relay'e gerek kalmadan).
 * Redis'e yayın başarısız olursa yerel oturumlara yine de teslim edilir (kısmi kesintide en iyi çaba).
 */
public class RedisRealtimeFanout implements RealtimeFanout, MessageListener {

    private static final Logger log = LoggerFactory.getLogger(RedisRealtimeFanout.class);

    private final StringRedisTemplate redis;
    private final SimpMessagingTemplate messaging;
    private final JsonMapper json;
    private final String channel;

    record Envelope(List<UUID> users, String destination, JsonNode payload) {}

    public RedisRealtimeFanout(StringRedisTemplate redis, SimpMessagingTemplate messaging, JsonMapper json,
                               String channel) {
        this.redis = redis;
        this.messaging = messaging;
        this.json = json;
        this.channel = channel;
    }

    public String channel() {
        return channel;
    }

    @Override
    public void sendToUsers(Collection<UUID> userIds, String destination, Object payload) {
        if (userIds.isEmpty()) {
            return;
        }
        Envelope envelope = new Envelope(List.copyOf(userIds), destination, json.valueToTree(payload));
        try {
            redis.convertAndSend(channel, json.writeValueAsString(envelope));
        } catch (RuntimeException e) {
            log.warn("Redis yayını başarısız, yalnızca yerel teslim yapılıyor: {}", e.toString());
            deliverLocally(envelope);
        }
    }

    @Override
    public void onMessage(Message message, byte[] pattern) {
        try {
            deliverLocally(json.readValue(new String(message.getBody(), StandardCharsets.UTF_8), Envelope.class));
        } catch (RuntimeException e) {
            log.warn("Geçersiz realtime zarfı yok sayıldı: {}", e.toString());
        }
    }

    private void deliverLocally(Envelope envelope) {
        // Basit broker, bu instance'ta oturumu olmayan kullanıcı için hiçbir şey yapmaz
        for (UUID user : envelope.users()) {
            messaging.convertAndSendToUser(user.toString(), envelope.destination(), envelope.payload());
        }
    }
}
