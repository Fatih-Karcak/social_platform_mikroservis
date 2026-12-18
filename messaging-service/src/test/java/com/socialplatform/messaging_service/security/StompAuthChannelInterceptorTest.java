package com.socialplatform.messaging_service.security;

import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.Test;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageDeliveryException;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;

import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class StompAuthChannelInterceptorTest {

    private static final String SECRET = "test-secret-test-secret-test-secret-1234";
    private final StompAuthChannelInterceptor interceptor = new StompAuthChannelInterceptor(new JwtService(SECRET));

    private static Message<byte[]> frame(StompCommand cmd, String auth, String destination, boolean authenticated) {
        StompHeaderAccessor acc = StompHeaderAccessor.create(cmd);
        if (auth != null) acc.addNativeHeader("Authorization", auth);
        if (destination != null) acc.setDestination(destination);
        if (authenticated) {
            acc.setUser(new UsernamePasswordAuthenticationToken(new AuthenticatedUser(UUID.randomUUID(), "u"), null, List.of()));
        }
        acc.setLeaveMutable(true);
        return MessageBuilder.createMessage(new byte[0], acc.getMessageHeaders());
    }

    private static String token(UUID id) {
        return Jwts.builder().issuer("social-platform").subject(id.toString()).claim("username", "ali")
                .claim("type", "access").expiration(new Date(System.currentTimeMillis() + 60_000))
                .signWith(Keys.hmacShaKeyFor(SECRET.getBytes(StandardCharsets.UTF_8))).compact();
    }

    @Test
    void connectWithValidTokenSetsPrincipalNamedByUserId() {
        UUID id = UUID.randomUUID();
        Message<?> result = interceptor.preSend(frame(StompCommand.CONNECT, "Bearer " + token(id), null, false), null);
        assertThat(StompHeaderAccessor.wrap(result).getUser().getName()).isEqualTo(id.toString());
    }

    @Test
    void connectWithoutTokenIsRejected() {
        assertThatThrownBy(() -> interceptor.preSend(frame(StompCommand.CONNECT, null, null, false), null))
                .isInstanceOf(MessageDeliveryException.class);
        assertThatThrownBy(() -> interceptor.preSend(frame(StompCommand.CONNECT, "Bearer junk", null, false), null))
                .isInstanceOf(MessageDeliveryException.class);
    }

    @Test
    void subscribeOnlyAllowedToOwnUserQueues() {
        interceptor.preSend(frame(StompCommand.SUBSCRIBE, null, "/user/queue/messages", true), null);
        assertThatThrownBy(() -> interceptor.preSend(frame(StompCommand.SUBSCRIBE, null, "/queue/messages", true), null))
                .isInstanceOf(MessageDeliveryException.class);
        assertThatThrownBy(() -> interceptor.preSend(frame(StompCommand.SUBSCRIBE, null, "/user/queue/messages", false), null))
                .isInstanceOf(MessageDeliveryException.class);
    }

    @Test
    void sendRequiresAuthentication() {
        assertThatThrownBy(() -> interceptor.preSend(frame(StompCommand.SEND, null, "/app/chat.send", false), null))
                .isInstanceOf(MessageDeliveryException.class);
    }
}
