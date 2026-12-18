package com.socialplatform.messaging_service.config;

import com.socialplatform.common.realtime.RedisRealtimeFanout;
import com.socialplatform.common.security.JwtVerifier;
import com.socialplatform.common.security.RedisTokenRevocationStore;
import com.socialplatform.common.security.StompAuthChannelInterceptor;
import com.socialplatform.common.security.TokenRevocationStore;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Lazy;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.listener.ChannelTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.scheduling.annotation.EnableScheduling;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.util.Optional;

/** Çok instance'lı gerçek zamanlı iletim ve WebSocket kimlik doğrulaması. */
@Configuration
@EnableScheduling
public class RealtimeConfig {

    @Bean
    public TokenRevocationStore tokenRevocationStore(StringRedisTemplate redis) {
        return new RedisTokenRevocationStore(redis);
    }

    @Bean
    public StompAuthChannelInterceptor stompAuthChannelInterceptor(JwtVerifier verifier,
                                                                   TokenRevocationStore revocations, Clock clock) {
        return new StompAuthChannelInterceptor(verifier, Optional.of(revocations), clock);
    }

    /** {@code @Lazy}: SimpMessagingTemplate, WebSocket yapılandırmasıyla döngüsel bağımlılık oluşturmasın. */
    @Bean
    public RedisRealtimeFanout realtimeFanout(StringRedisTemplate redis, @Lazy SimpMessagingTemplate messaging,
                                              JsonMapper json) {
        return new RedisRealtimeFanout(redis, messaging, json, "realtime:messaging");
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
