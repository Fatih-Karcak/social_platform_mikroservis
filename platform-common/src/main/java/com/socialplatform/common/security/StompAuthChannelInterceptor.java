package com.socialplatform.common.security;

import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.MessageDeliveryException;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;

import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.messaging.simp.SimpMessageType;
import org.springframework.messaging.support.MessageBuilder;

import java.security.Principal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * STOMP kimlik doğrulama ve İŞLEM BAZINDA yetkilendirme.
 * <ul>
 *   <li>JWT URL'de değil CONNECT frame'inin {@code Authorization} başlığında gelir (loglara/geçmişe düşmez)</li>
 *   <li>WebSocket oturumu saatlerce açık kalabilir: token süresi ve iptal durumu yalnızca CONNECT'te değil
 *       her SEND/SUBSCRIBE'da yeniden kontrol edilir. Süresi dolan oturum ERROR frame ile kapatılır,
 *       istemci taze token ile yeniden bağlanır.</li>
 *   <li>SUBSCRIBE yalnızca kullanıcının kendi kuyruklarına, SEND yalnızca uygulama hedeflerine izinlidir</li>
 *   <li>Yalnızca dinleyen (hiç frame göndermeyen) bir oturum da süresi dolduktan veya "tüm cihazlardan çıkış"
 *       sonrasında push almaya devam edemez: {@link #outbound()} giden her MESSAGE'da oturumu yeniden kontrol eder
 *       ve gerekirse mesaj yerine ERROR frame göndererek bağlantıyı kapattırır.</li>
 * </ul>
 */
public class StompAuthChannelInterceptor implements ChannelInterceptor {

    public static final String SESSION_EXPIRED = "SESSION_EXPIRED";

    private final JwtVerifier verifier;
    private final Optional<TokenRevocationStore> revocations;
    private final Clock clock;
    private final List<String> subscribePrefixes;
    private final List<String> sendPrefixes;
    private final Duration revocationCheckInterval;
    /** Açık oturumlar: CONNECT'te eklenir, DISCONNECT'te (bağlantı koptuğunda da gelir) silinir. */
    private final Map<String, SessionState> sessions = new ConcurrentHashMap<>();
    private final ChannelInterceptor outbound = new OutboundGuard();

    public StompAuthChannelInterceptor(JwtVerifier verifier, Optional<TokenRevocationStore> revocations, Clock clock) {
        this(verifier, revocations, clock, List.of("/user/queue/"), List.of("/app/"));
    }

    public StompAuthChannelInterceptor(JwtVerifier verifier, Optional<TokenRevocationStore> revocations, Clock clock,
                                       List<String> subscribePrefixes, List<String> sendPrefixes) {
        this(verifier, revocations, clock, subscribePrefixes, sendPrefixes, Duration.ofSeconds(15));
    }

    public StompAuthChannelInterceptor(JwtVerifier verifier, Optional<TokenRevocationStore> revocations, Clock clock,
                                       List<String> subscribePrefixes, List<String> sendPrefixes,
                                       Duration revocationCheckInterval) {
        this.verifier = verifier;
        this.revocationCheckInterval = revocationCheckInterval;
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
                if (accessor.getSessionId() != null) {
                    sessions.put(accessor.getSessionId(), new SessionState(user, clock.instant()));
                }
            }
            case DISCONNECT -> {
                if (accessor.getSessionId() != null) {
                    sessions.remove(accessor.getSessionId());
                }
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

    /** {@code clientOutboundChannel}'a eklenecek kontrol (bkz. sınıf açıklaması). */
    public ChannelInterceptor outbound() {
        return outbound;
    }

    int openSessions() {
        return sessions.size();
    }

    /** Oturum başına iptal kontrolü en fazla {@code revocationCheckInterval}'da bir yapılır (her push'ta Redis'e gidilmez). */
    private static final class SessionState {
        final AuthenticatedUser user;
        volatile Instant lastRevocationCheck;
        volatile boolean revoked;

        SessionState(AuthenticatedUser user, Instant checkedAt) {
            this.user = user;
            this.lastRevocationCheck = checkedAt;
        }
    }

    private boolean stillActive(SessionState state) {
        Instant now = clock.instant();
        if (state.revoked || state.user.isExpired(now)) {
            return false;
        }
        if (revocations.isPresent() && !now.isBefore(state.lastRevocationCheck.plus(revocationCheckInterval))) {
            state.lastRevocationCheck = now;
            state.revoked = revocations.get().isRevoked(state.user);
        }
        return !state.revoked;
    }

    private final class OutboundGuard implements ChannelInterceptor {
        @Override
        public Message<?> preSend(Message<?> message, MessageChannel channel) {
            if (SimpMessageHeaderAccessor.getMessageType(message.getHeaders()) != SimpMessageType.MESSAGE) {
                return message;
            }
            String sessionId = SimpMessageHeaderAccessor.getSessionId(message.getHeaders());
            SessionState state = sessionId == null ? null : sessions.get(sessionId);
            if (state == null || stillActive(state)) {
                return message;
            }
            sessions.remove(sessionId);
            StompHeaderAccessor error = StompHeaderAccessor.create(StompCommand.ERROR);
            error.setMessage(SESSION_EXPIRED);
            error.setSessionId(sessionId);
            error.setLeaveMutable(true);
            return MessageBuilder.createMessage(new byte[0], error.getMessageHeaders());
        }
    }
}
