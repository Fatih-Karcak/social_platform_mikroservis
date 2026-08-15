package com.socialplatform.messaging_service.config;

import com.socialplatform.messaging_service.security.JwtHandshakeHandler;
import com.socialplatform.messaging_service.security.JwtHandshakeInterceptor;
import org.springframework.context.annotation.Configuration;
import org.springframework.messaging.simp.config.MessageBrokerRegistry;
import org.springframework.web.socket.config.annotation.EnableWebSocketMessageBroker;
import org.springframework.web.socket.config.annotation.StompEndpointRegistry;
import org.springframework.web.socket.config.annotation.WebSocketMessageBrokerConfigurer;
@Configuration
@EnableWebSocketMessageBroker
public class WebSocketConfig implements WebSocketMessageBrokerConfigurer {

    private final JwtHandshakeInterceptor jwtHandshakeInterceptor;

    public WebSocketConfig(JwtHandshakeInterceptor jwtHandshakeInterceptor) {
        this.jwtHandshakeInterceptor = jwtHandshakeInterceptor;
    }

    @Override
    public void registerStompEndpoints(StompEndpointRegistry registry) {
        registry.addEndpoint("/ws")
                .addInterceptors(jwtHandshakeInterceptor)            .setHandshakeHandler(new JwtHandshakeHandler())   // ← bu satırı ekle

                .setAllowedOriginPatterns("*") // production'da spesifik origin'lerle sınırla
                .withSockJS(); // tarayıcı fallback desteği
    }

    @Override
    public void configureMessageBroker(MessageBrokerRegistry registry) {
        // /topic -> broadcast (grup sohbetleri), /queue -> kullanıcıya özel mesaj
        registry.enableSimpleBroker("/topic", "/queue");
        registry.setApplicationDestinationPrefixes("/app");
        registry.setUserDestinationPrefix("/user");
    }
}