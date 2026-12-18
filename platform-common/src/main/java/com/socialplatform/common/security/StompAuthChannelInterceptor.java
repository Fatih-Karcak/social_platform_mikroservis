package com.socialplatform.common.security;

import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.MessageDeliveryException;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;

import java.security.Principal;
import java.time.Clock;
import java.util.List;
import java.util.Optional;

/**
 * STOMP kimlik doğrulama ve İŞLEM BAZINDA yetkilendirme.
 * <ul>
 *   <li>JWT URL'de değil CONNECT frame'inin {@code Authorization} başlığında gelir (loglara/geçmişe düşmez)</li>
 *   <li>WebSocket oturumu saatlerce açık kalabilir: token süresi ve iptal durumu yalnızca CONNECT'te değil
 *       her SEND/SUBSCRIBE'da yeniden kontrol edilir. Süresi dolan oturum ERROR frame ile kapatılır,
 *       istemci taze token ile yeniden bağlanır.</li>
 *   <li>SUBSCRIBE yalnızca kullanıcının kendi kuyruklarına, SEND yalnızca uygulama hedeflerine izinlidir</li>
 * </ul>
 */
public class StompAuthChannelInterceptor implements ChannelInterceptor {

    public static final String SESSION_EXPIRED = "SESSION_EXPIRED";

    private final JwtVerifier verifier;
    private final Optional<TokenRevocationStore> revocations;
    private final Clock clock;
    private final List<String> subscribePrefixes;
    private final List<String> sendPrefixes;

    public StompAuthChannelInterceptor(JwtVerifier verifier, Optional<TokenRevocationStore> revocations, Clock clock) {
        this(verifier, revocations, clock, List.of("/user/queue/"), List.of("/app/"));
    }

    public StompAuthChannelInterceptor(JwtVerifier verifier, Optional<TokenRevocationStore> revocations, Clock clock,
                                       List<String> subscribePrefixes, List<String> sendPrefixes) {
        this.verifier = verifier;
        this.revocations = revocations;
        this.clock = clock;
        this.subscribePrefixes = List.copyOf(subscribePrefixes);
        this.sendPrefixes = List.copyOf(sendPrefixes);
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
                AuthenticatedUser user = verifier.validateBearer(accessor.getFirstNativeHeader("Authorization"))
                        .filter(this::isActive)
                        .orElseThrow(() -> new MessageDeliveryException("Kimlik doğrulama başarısız"));
                accessor.setUser(new UsernamePasswordAuthenticationToken(user, null, List.of()));
            }
            case SUBSCRIBE -> {
                requireActiveUser(accessor.getUser());
                requirePrefix(accessor.getDestination(), subscribePrefixes, "Bu hedefe abone olunamaz");
            }
            case SEND -> {
                requireActiveUser(accessor.getUser());
                requirePrefix(accessor.getDestination(), sendPrefixes, "Bu hedefe gönderilemez");
            }
            default -> { }
        }
        return message;
    }

    private boolean isActive(AuthenticatedUser user) {
        return !user.isExpired(clock.instant()) && revocations.map(r -> !r.isRevoked(user)).orElse(true);
    }

    private void requireActiveUser(Principal principal) {
        if (principal == null) {
            throw new MessageDeliveryException("Kimlik doğrulaması gerekli");
        }
        if (!isActive(CurrentUser.of(principal))) {
            throw new MessageDeliveryException(SESSION_EXPIRED);
        }
    }

    private static void requirePrefix(String destination, List<String> prefixes, String error) {
        if (destination == null || destination.contains("..")
                || prefixes.stream().noneMatch(destination::startsWith)) {
            throw new MessageDeliveryException(error);
        }
    }
}
