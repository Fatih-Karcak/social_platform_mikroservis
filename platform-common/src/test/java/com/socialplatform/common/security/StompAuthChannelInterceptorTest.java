package com.socialplatform.common.security;

import org.junit.jupiter.api.Test;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.MessageDeliveryException;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.messaging.simp.SimpMessageType;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.MessageBuilder;

import java.security.KeyPair;
import java.security.Principal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

class StompAuthChannelInterceptorTest {

    private final KeyPair keys = TestKeys.ec();
    private final JwtIssuer issuer = new JwtIssuer(keys.getPrivate(), keys.getPublic(), 900, Clock.systemUTC());
    private final JwtVerifier verifier = new JwtVerifier(TestKeys.publicB64(keys));
    private final MessageChannel channel = mock(MessageChannel.class);
    private final UUID userId = UUID.randomUUID();

    private static Message<byte[]> frame(StompCommand command, String destination, String auth, Principal user) {
        StompHeaderAccessor accessor = StompHeaderAccessor.create(command);
        if (destination != null) accessor.setDestination(destination);
        if (auth != null) accessor.addNativeHeader("Authorization", auth);
        if (user != null) accessor.setUser(user);
        accessor.setSessionId("s1");
        accessor.setLeaveMutable(true);
        return MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());
    }

    private Principal connect(StompAuthChannelInterceptor interceptor) {
        Message<?> result = interceptor.preSend(
                frame(StompCommand.CONNECT, null, "Bearer " + issuer.issue(userId, "ayse"), null), channel);
        return StompHeaderAccessor.wrap(result).getUser();
    }

    @Test
    void connectRequiresValidToken() {
        var interceptor = new StompAuthChannelInterceptor(verifier, Optional.empty(), Clock.systemUTC());
        assertThat(CurrentUser.of(connect(interceptor)).id()).isEqualTo(userId);
        assertThatThrownBy(() -> interceptor.preSend(frame(StompCommand.CONNECT, null, null, null), channel))
                .isInstanceOf(MessageDeliveryException.class);
        assertThatThrownBy(() -> interceptor.preSend(frame(StompCommand.CONNECT, null, "Bearer junk", null), channel))
                .isInstanceOf(MessageDeliveryException.class);
    }

    @Test
    void subscriptionLimitedToOwnQueues() {
        var interceptor = new StompAuthChannelInterceptor(verifier, Optional.empty(), Clock.systemUTC());
        Principal user = connect(interceptor);
        interceptor.preSend(frame(StompCommand.SUBSCRIBE, "/user/queue/messages", null, user), channel);
        for (String forbidden : new String[]{"/queue/messages", "/topic/all", "/user/" + UUID.randomUUID() + "/queue/messages",
                "/user/queue/../../topic"}) {
            assertThatThrownBy(() -> interceptor.preSend(frame(StompCommand.SUBSCRIBE, forbidden, null, user), channel))
                    .as(forbidden).isInstanceOf(MessageDeliveryException.class);
        }
        assertThatThrownBy(() -> interceptor.preSend(frame(StompCommand.SUBSCRIBE, "/user/queue/messages", null, null), channel))
                .isInstanceOf(MessageDeliveryException.class);
    }

    @Test
    void sendOnlyToApplicationDestinations() {
        var interceptor = new StompAuthChannelInterceptor(verifier, Optional.empty(), Clock.systemUTC());
        Principal user = connect(interceptor);
        interceptor.preSend(frame(StompCommand.SEND, "/app/chat.send", null, user), channel);
        // Doğrudan broker hedefine yazarak başka kullanıcının kuyruğuna mesaj enjekte etme denemesi
        assertThatThrownBy(() -> interceptor.preSend(
                frame(StompCommand.SEND, "/user/" + UUID.randomUUID() + "/queue/messages", null, user), channel))
                .isInstanceOf(MessageDeliveryException.class);
    }

    /** Uzun ömürlü WebSocket: token süresi dolduktan sonra oturum işlem yapamaz. */
    @Test
    void sessionStopsWorkingAfterTokenExpiry() {
        var clock = new MutableClock(Instant.now());
        var interceptor = new StompAuthChannelInterceptor(verifier, Optional.empty(), clock);
        Principal user = connect(interceptor);
        clock.advance(Duration.ofMinutes(16));
        assertThatThrownBy(() -> interceptor.preSend(frame(StompCommand.SEND, "/app/chat.send", null, user), channel))
                .isInstanceOf(MessageDeliveryException.class)
                .hasMessageContaining(StompAuthChannelInterceptor.SESSION_EXPIRED);
    }

    /** "Tüm cihazlardan çık" sonrası açık WebSocket oturumu da kapanır. */
    @Test
    void revokedSessionIsRejected() {
        var revocations = new InMemoryRevocations();
        var interceptor = new StompAuthChannelInterceptor(verifier, Optional.of(revocations), Clock.systemUTC());
        Principal user = connect(interceptor);
        revocations.revokeAllIssuedBefore(userId, Instant.now(), Duration.ofMinutes(15));
        assertThatThrownBy(() -> interceptor.preSend(frame(StompCommand.SEND, "/app/chat.send", null, user), channel))
                .hasMessageContaining(StompAuthChannelInterceptor.SESSION_EXPIRED);
    }

    private static Message<byte[]> push() {
        SimpMessageHeaderAccessor accessor = SimpMessageHeaderAccessor.create(SimpMessageType.MESSAGE);
        accessor.setSessionId("s1");
        accessor.setDestination("/user/queue/messages");
        accessor.setLeaveMutable(true);
        return MessageBuilder.createMessage("{}".getBytes(), accessor.getMessageHeaders());
    }

    private static boolean closesSession(Message<?> outgoing) {
        return StompHeaderAccessor.wrap(outgoing).getCommand() == StompCommand.ERROR
                && StompAuthChannelInterceptor.SESSION_EXPIRED.equals(StompHeaderAccessor.wrap(outgoing).getMessage());
    }

    /** Hiç frame göndermeyen, yalnızca dinleyen oturum da token süresi dolunca push almayı bırakır. */
    @Test
    void listeningSessionIsClosedOnFirstPushAfterExpiry() {
        var clock = new MutableClock(Instant.now());
        var interceptor = new StompAuthChannelInterceptor(verifier, Optional.empty(), clock);
        connect(interceptor);
        assertThat(closesSession(interceptor.outbound().preSend(push(), channel))).isFalse();

        clock.advance(Duration.ofMinutes(16));
        assertThat(closesSession(interceptor.outbound().preSend(push(), channel))).isTrue();
        assertThat(interceptor.openSessions()).isZero();
    }

    @Test
    void listeningSessionIsClosedAfterLogoutAllWithinCheckInterval() {
        var clock = new MutableClock(Instant.now());
        var revocations = new InMemoryRevocations();
        var interceptor = new StompAuthChannelInterceptor(verifier, Optional.of(revocations), clock,
                java.util.List.of("/user/queue/"), java.util.List.of("/app/"), Duration.ofSeconds(15));
        connect(interceptor);
        revocations.revokeAllIssuedBefore(userId, clock.instant().plusSeconds(1), Duration.ofMinutes(15));

        clock.advance(Duration.ofSeconds(5));
        assertThat(closesSession(interceptor.outbound().preSend(push(), channel)))
                .as("Redis her push'ta sorgulanmaz").isFalse();
        clock.advance(Duration.ofSeconds(11));
        assertThat(closesSession(interceptor.outbound().preSend(push(), channel))).isTrue();
    }

    @Test
    void disconnectForgetsSession() {
        var interceptor = new StompAuthChannelInterceptor(verifier, Optional.empty(), Clock.systemUTC());
        Principal user = connect(interceptor);
        assertThat(interceptor.openSessions()).isEqualTo(1);
        interceptor.preSend(frame(StompCommand.DISCONNECT, null, null, user), channel);
        assertThat(interceptor.openSessions()).isZero();
    }

    static final class InMemoryRevocations implements TokenRevocationStore {
        private final java.util.Map<UUID, Long> cutoffs = new java.util.concurrent.ConcurrentHashMap<>();
        @Override public void revokeAllIssuedBefore(UUID userId, Instant instant, Duration retention) {
            cutoffs.put(userId, TokenRevocationStore.cutoffEpochSecond(instant));
        }
        @Override public boolean isRevoked(AuthenticatedUser user) {
            Long c = cutoffs.get(user.id());
            return c != null && user.issuedAt().getEpochSecond() < c;
        }
    }

    static final class MutableClock extends Clock {
        private Instant now;
        MutableClock(Instant now) { this.now = now; }
        void advance(Duration d) { now = now.plus(d); }
        @Override public ZoneOffset getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(java.time.ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    }
}
