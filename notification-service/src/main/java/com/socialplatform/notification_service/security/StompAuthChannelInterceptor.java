package com.socialplatform.notification_service.security;

import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.MessageDeliveryException;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * STOMP seviyesinde kimlik doğrulama ve yetkilendirme (Spring "Token Authentication" önerisi).
 * <ul>
 *   <li>JWT, URL query parametresi yerine CONNECT frame'inin {@code Authorization} header'ında gelir
 *       → token erişim loglarına / tarayıcı geçmişine düşmez</li>
 *   <li>SUBSCRIBE yalnızca kullanıcının kendi kuyruklarına ({@code /user/queue/**}) izinlidir</li>
 *   <li>Kimliği doğrulanmamış SEND/SUBSCRIBE reddedilir</li>
 * </ul>
 */
@Component
public class StompAuthChannelInterceptor implements ChannelInterceptor {

    private static final String BEARER = "Bearer ";
    private final JwtService jwtService;

    public StompAuthChannelInterceptor(JwtService jwtService) {
        this.jwtService = jwtService;
    }

    @Override
    public Message<?> preSend(Message<?> message, MessageChannel channel) {
        StompHeaderAccessor accessor = MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
        if (accessor == null || accessor.getCommand() == null) {
            return message;
        }
        StompCommand command = accessor.getCommand();
        switch (command) {
            case CONNECT, STOMP -> {
                String header = accessor.getFirstNativeHeader("Authorization");
                AuthenticatedUser user = header != null && header.startsWith(BEARER)
                        ? jwtService.validate(header.substring(BEARER.length())).orElse(null)
                        : null;
                if (user == null) {
                    throw new MessageDeliveryException("Kimlik doğrulama başarısız");
                }
                // Principal adı = userId → convertAndSendToUser(userId, ...) doğru oturuma gider
                accessor.setUser(new UsernamePasswordAuthenticationToken(user, null, List.of()));
            }
            case SUBSCRIBE -> {
                requireUser(accessor);
                String destination = accessor.getDestination();
                if (destination == null || !destination.startsWith("/user/queue/")) {
                    throw new MessageDeliveryException("Bu hedefe abone olunamaz");
                }
            }
            case SEND -> requireUser(accessor);
            default -> { }
        }
        return message;
    }

    private static void requireUser(StompHeaderAccessor accessor) {
        if (accessor.getUser() == null) {
            throw new MessageDeliveryException("Kimlik doğrulaması gerekli");
        }
    }

    /** STOMP oturumundaki Principal'dan kimliği çıkarır. */
    public static AuthenticatedUser userOf(java.security.Principal principal) {
        if (principal instanceof UsernamePasswordAuthenticationToken token
                && token.getPrincipal() instanceof AuthenticatedUser user) {
            return user;
        }
        throw new MessageDeliveryException("Kimlik doğrulaması gerekli");
    }
}
