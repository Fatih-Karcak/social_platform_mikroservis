package com.socialplatform.messaging_service.it;

import com.socialplatform.common.security.AuthenticatedUser;
import com.socialplatform.messaging_service.document.KnownUser;
import com.socialplatform.messaging_service.service.MessagingService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.messaging.converter.StringMessageConverter;
import org.springframework.messaging.simp.stomp.StompFrameHandler;
import org.springframework.messaging.simp.stomp.StompHeaders;
import org.springframework.messaging.simp.stomp.StompSession;
import org.springframework.messaging.simp.stomp.StompSessionHandlerAdapter;
import org.springframework.web.socket.WebSocketHttpHeaders;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.messaging.WebSocketStompClient;

import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Gerçek STOMP istemcisiyle uçtan uca WebSocket testleri (kimlik doğrulama, yetki, gerçek zamanlı iletim). */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "websocket.allowed-origins=http://localhost")
class ChatWebSocketIT extends MessagingTestSupport {

    @LocalServerPort int port;
    @Autowired MongoTemplate mongo;
    @Autowired MessagingService service;
    @Autowired com.socialplatform.common.security.TokenRevocationStore revocations;
    private final List<StompSession> sessions = new ArrayList<>();

    @AfterEach
    void close() {
        sessions.forEach(s -> { if (s.isConnected()) s.disconnect(); });
    }

    private AuthenticatedUser newUser(String name) {
        UUID id = UUID.randomUUID();
        mongo.save(new KnownUser(id, name));
        return new AuthenticatedUser(id, name);
    }

    private StompSession connect(String authorization) throws Exception {
        var client = new WebSocketStompClient(new StandardWebSocketClient());
        // Text frames both ways; outgoing frames are declared as JSON like a browser client.
        client.setMessageConverter(new StringMessageConverter() {
            {
                addSupportedMimeTypes(org.springframework.util.MimeTypeUtils.APPLICATION_JSON);
            }
        });
        var http = new WebSocketHttpHeaders();
        http.setOrigin("http://localhost");
        var stomp = new StompHeaders();
        if (authorization != null) stomp.add("Authorization", authorization);
        StompSession session = client.connectAsync("ws://localhost:" + port + "/ws/chat", http, stomp,
                new StompSessionHandlerAdapter() {}).get(5, TimeUnit.SECONDS);
        sessions.add(session);
        return session;
    }

    private StompSession connect(AuthenticatedUser user) throws Exception {
        return connect("Bearer " + ISSUER.issue(user.id(), user.username()));
    }

    private static void sendJson(StompSession session, String destination, String json) {
        StompHeaders headers = new StompHeaders();
        headers.setDestination(destination);
        headers.setContentType(org.springframework.util.MimeTypeUtils.APPLICATION_JSON);
        session.send(headers, json);
    }

    private static BlockingQueue<String> subscribe(StompSession session, String destination) throws InterruptedException {
        BlockingQueue<String> queue = new LinkedBlockingQueue<>();
        session.subscribe(destination, new StompFrameHandler() {
            @Override public Type getPayloadType(StompHeaders headers) { return String.class; }
            @Override public void handleFrame(StompHeaders headers, Object payload) { queue.add((String) payload); }
        });
        Thread.sleep(300); // aboneliğin sunucuya ulaşması
        return queue;
    }

    @Test
    void messageIsDeliveredInRealTimeToRecipientAndSendersOtherDevices() throws Exception {
        var ali = newUser("ali");
        var veli = newUser("veli");
        String cid = service.openDirect(ali.id(), veli.id()).id();

        StompSession aliPhone = connect(ali);
        StompSession aliLaptop = connect(ali);
        StompSession veliPhone = connect(veli);
        var aliLaptopInbox = subscribe(aliLaptop, "/user/queue/messages");
        var veliInbox = subscribe(veliPhone, "/user/queue/messages");
        subscribe(aliPhone, "/user/queue/messages");

        sendJson(aliPhone, "/app/chat.send",
                "{\"conversationId\":\"" + cid + "\",\"content\":\"merhaba\",\"clientMessageId\":\"c1\"}");

        String received = veliInbox.poll(5, TimeUnit.SECONDS);
        assertThat(received).contains("\"type\":\"message\"").contains("merhaba").contains("\"seq\":1");
        assertThat(aliLaptopInbox.poll(5, TimeUnit.SECONDS)).contains("merhaba");

        // Okundu bilgisi gönderene anlık ulaşır
        sendJson(veliPhone, "/app/chat.read", "{\"conversationId\":\"" + cid + "\",\"seq\":1}");
        String receipt = aliLaptopInbox.poll(5, TimeUnit.SECONDS);
        assertThat(receipt).contains("\"type\":\"receipt\"").contains(veli.id().toString()).contains("\"readSeq\":1");
    }

    @Test
    void connectWithoutValidTokenIsRejected() {
        assertThatThrownBy(() -> connect((String) null)).isInstanceOf(ExecutionException.class);
        assertThatThrownBy(() -> connect("Bearer forged.token.value")).isInstanceOf(ExecutionException.class);
    }

    /**
     * Güvenlik regresyonu: önceki sürümde SEND hedefi kontrol edilmiyordu; saldırgan doğrudan
     * {@code /user/{kurban}/queue/messages}'a yazarak kurbanın arayüzüne sahte mesaj enjekte edebiliyordu.
     */
    @Test
    void cannotInjectFramesIntoAnotherUsersQueue() throws Exception {
        var victim = newUser("victim");
        var attacker = newUser("attacker");
        StompSession victimSession = connect(victim);
        var victimInbox = subscribe(victimSession, "/user/queue/messages");

        StompSession attackerSession = connect(attacker);
        attackerSession.send("/user/" + victim.id() + "/queue/messages",
                "{\"type\":\"message\",\"message\":{\"content\":\"SAHTE\"}}");

        assertThat(victimInbox.poll(2, TimeUnit.SECONDS)).isNull();
    }

    @Test
    void cannotSubscribeToAnotherUsersQueueOrBroadcastTopics() throws Exception {
        var victim = newUser("victim");
        var attacker = newUser("attacker");
        String cid = service.openDirect(victim.id(), newUser("friend").id()).id();
        StompSession attackerSession = connect(attacker);
        var stolen = subscribe(attackerSession, "/user/" + victim.id() + "/queue/messages");

        service.sendMessage(victim, cid, "özel", null);
        assertThat(stolen.poll(2, TimeUnit.SECONDS)).isNull();
    }

    /**
     * Güvenlik regresyonu: önceden yalnızca dinleyen (frame göndermeyen) bir oturum, "tüm cihazlardan çıkış"
     * veya token süresi dolduktan sonra da mesaj almaya devam ediyordu.
     */
    @Test
    void listeningSessionIsClosedAfterLogoutAll() throws Exception {
        var sender = newUser("sender");
        var victim = newUser("stolen-device");
        String cid = service.openDirect(sender.id(), victim.id()).id();
        StompSession stolenDevice = connect(victim);
        var inbox = subscribe(stolenDevice, "/user/queue/messages");

        service.sendMessage(sender, cid, "önce", null);
        assertThat(inbox.poll(5, TimeUnit.SECONDS)).contains("önce");

        revocations.revokeAllIssuedBefore(victim.id(), java.time.Instant.now(), java.time.Duration.ofMinutes(16));
        service.sendMessage(sender, cid, "sonra", null);

        assertThat(inbox.poll(2, TimeUnit.SECONDS)).isNull();
        org.awaitility.Awaitility.await().atMost(java.time.Duration.ofSeconds(5))
                .until(() -> !stolenDevice.isConnected());
    }

    @Test
    void nonParticipantSendReturnsErrorWithClientMessageId() throws Exception {
        var a = newUser("a");
        var b = newUser("b");
        var outsider = newUser("outsider");
        String cid = service.openDirect(a.id(), b.id()).id();
        StompSession session = connect(outsider);
        var errors = subscribe(session, "/user/queue/errors");

        sendJson(session, "/app/chat.send", "{\"conversationId\":\"" + cid + "\",\"content\":\"x\",\"clientMessageId\":\"m-42\"}");

        String error = errors.poll(5, TimeUnit.SECONDS);
        assertThat(error).contains("Sohbet bulunamadı").contains("m-42");
        assertThat(service.getConversation(cid, a.id()).lastMessageSeq()).isZero();
    }
}
