package com.socialplatform.notification_service.config;

import com.socialplatform.common.realtime.RedisRealtimeFanout;
import com.socialplatform.common.security.JwtVerifier;
import com.socialplatform.common.security.RedisTokenRevocationStore;
import com.socialplatform.common.security.StompAuthChannelInterceptor;
import com.socialplatform.common.security.TokenRevocationStore;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Lazy;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.listener.ChannelTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Optional;

/**
 * WebSocket kimlik doğrulaması ve instance'lar arası anlık iletim.
 * Önceden bildirim yalnızca olayı tüketen instance'a bağlı kullanıcıya ulaşıyordu; birden fazla
 * instance'ta alıcı başka bir instance'a bağlıysa anlık bildirim kayboluyordu.
 */
@Configuration
public class RealtimeConfig {

    @Bean
    public TokenRevocationStore tokenRevocationStore(StringRedisTemplate redis) {
        return new RedisTokenRevocationStore(redis);
    }

    /** İstemci yalnızca kendi kuyruğuna abone olabilir; bu serviste uygulama hedefi yoktur (SEND tamamen kapalı). */
    @Bean
    public StompAuthChannelInterceptor stompAuthChannelInterceptor(
            JwtVerifier verifier, TokenRevocationStore revocations, Clock clock,
            @Value("${realtime.revocation-check-interval:PT15S}") Duration revocationCheckInterval) {
        return new StompAuthChannelInterceptor(verifier, Optional.of(revocations), clock,
                List.of("/user/queue/"), List.of(), revocationCheckInterval);
    }

    @Bean
    public RedisRealtimeFanout realtimeFanout(StringRedisTemplate redis, @Lazy SimpMessagingTemplate messaging,
                                              JsonMapper json) {
        return new RedisRealtimeFanout(redis, messaging, json, "realtime:notifications");
    }

    @Bean
    public RedisMessageListenerContainer realtimeListenerContainer(RedisConnectionFactory factory,
                                                                   RedisRealtimeFanout fanout) {
        var container = new RedisMessageListenerContainer();
        container.setConnectionFactory(factory);
        container.addMessageListener(fanout, new ChannelTopic(fanout.channel()));
        return container;
    }
}
