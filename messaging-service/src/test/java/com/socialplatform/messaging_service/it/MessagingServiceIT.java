package com.socialplatform.messaging_service.it;

import com.socialplatform.common.security.AuthenticatedUser;
import com.socialplatform.messaging_service.config.MongoSchemaInitializer;
import com.socialplatform.messaging_service.document.ChatMessage;
import com.socialplatform.messaging_service.document.KnownUser;
import com.socialplatform.messaging_service.dto.MessagingDtos.ConversationResponse;
import com.socialplatform.messaging_service.dto.MessagingDtos.MessageResponse;
import com.socialplatform.messaging_service.event.MessageEventRelay;
import com.socialplatform.messaging_service.exception.MessagingExceptions;
import com.socialplatform.messaging_service.service.MessagingService;
import com.socialplatform.messaging_service.service.SendRateLimiter;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.bson.Document;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.data.mongodb.core.query.Criteria.where;
import static org.springframework.data.mongodb.core.query.Query.query;

@SpringBootTest
class MessagingServiceIT extends MessagingTestSupport {

    @Autowired MessagingService service;
    @Autowired MongoTemplate mongo;
    @Autowired StringRedisTemplate redis;
    @Autowired MongoSchemaInitializer schema;

    private AuthenticatedUser newUser(String name) {
        UUID id = UUID.randomUUID();
        mongo.save(new KnownUser(id, name));
        return new AuthenticatedUser(id, name);
    }

    private ConversationResponse dm(AuthenticatedUser a, AuthenticatedUser b) {
        return service.openDirect(a.id(), b.id());
    }

    @Test
    void concurrentSendersGetUniqueContiguousSequenceAndLatestPreview() throws Exception {
        var a = newUser("a");
        var b = newUser("b");
        String cid = dm(a, b).id();
        int total = 200;
        try (ExecutorService pool = Executors.newFixedThreadPool(16)) {
            List<Future<MessageResponse>> futures = new ArrayList<>();
            for (int i = 0; i < total; i++) {
                var sender = i % 2 == 0 ? a : b;
                int n = i;
                futures.add(pool.submit(() -> service.sendMessage(sender, cid, "m" + n, "c" + n)));
            }
            for (var f : futures) f.get();
        }
        List<Long> seqs = mongo.find(query(where("conversationId").is(cid)), ChatMessage.class)
                .stream().map(ChatMessage::getSeq).sorted().toList();
        assertThat(seqs).containsExactlyElementsOf(IntStream.rangeClosed(1, total).mapToObj(Long::valueOf).toList());

        var conversation = service.getConversation(cid, a.id());
        assertThat(conversation.lastMessageSeq()).isEqualTo(total);
        ChatMessage last = mongo.findOne(query(where("conversationId").is(cid).and("seq").is((long) total)), ChatMessage.class);
        assertThat(conversation.lastMessagePreview()).isEqualTo(last.getContent());
    }

    @Test
    void concurrentRetriesWithSameClientIdCreateExactlyOneMessage() throws Exception {
        var a = newUser("a");
        var b = newUser("b");
        String cid = dm(a, b).id();
        Set<String> ids = Collections.synchronizedSet(new HashSet<>());
        try (ExecutorService pool = Executors.newFixedThreadPool(20)) {
            List<Future<?>> futures = new ArrayList<>();
            for (int i = 0; i < 40; i++) {
                futures.add(pool.submit(() -> ids.add(service.sendMessage(a, cid, "selam", "same-client-id").id())));
            }
            for (var f : futures) f.get();
        }
        assertThat(ids).hasSize(1);
        assertThat(mongo.count(query(where("conversationId").is(cid)), ChatMessage.class)).isEqualTo(1);
    }

    @Test
    void concurrentOpenDirectYieldsSingleConversation() throws Exception {
        var a = newUser("a");
        var b = newUser("b");
        Set<String> ids = Collections.synchronizedSet(new HashSet<>());
        try (ExecutorService pool = Executors.newFixedThreadPool(10)) {
            List<Future<?>> futures = new ArrayList<>();
            for (int i = 0; i < 20; i++) {
                boolean flip = i % 2 == 0;
                futures.add(pool.submit(() -> ids.add((flip ? dm(a, b) : dm(b, a)).id())));
            }
            for (var f : futures) f.get();
        }
        assertThat(ids).hasSize(1);
    }

    @Test
    void unreadCountsAndReceiptsAreConsistent() {
        var a = newUser("a");
        var b = newUser("b");
        String cid = dm(a, b).id();
        service.sendMessage(a, cid, "1", null);
        service.sendMessage(a, cid, "2", null);
        MessageResponse third = service.sendMessage(a, cid, "3", null);

        assertThat(service.getConversation(cid, b.id()).unreadCount()).isEqualTo(3);
        assertThat(service.getConversation(cid, a.id()).unreadCount()).isZero();

        service.markDelivered(cid, b.id(), third.seq());
        var afterDelivery = service.getConversation(cid, a.id());
        assertThat(afterDelivery.deliveredSeq().get(b.id())).isEqualTo(3);
        assertThat(afterDelivery.readSeq().getOrDefault(b.id(), 0L)).isZero();

        service.markRead(cid, b.id(), 2L);
        assertThat(service.getConversation(cid, b.id()).unreadCount()).isEqualTo(1);
        // Okundu konumu geri gitmez ve mevcut mesajları aşamaz
        service.markRead(cid, b.id(), 1L);
        service.markRead(cid, b.id(), 999L);
        assertThat(service.getConversation(cid, a.id()).readSeq().get(b.id())).isEqualTo(3);

        // Yanıt veren, karşı tarafın mesajlarını okumuş sayılır
        service.sendMessage(b, cid, "cevap", null);
        assertThat(service.getConversation(cid, b.id()).unreadCount()).isZero();
        assertThat(service.getConversation(cid, a.id()).unreadCount()).isEqualTo(1);
    }

    @Test
    void historySupportsBackwardPagingAndForwardCatchUp() {
        var a = newUser("a");
        var b = newUser("b");
        String cid = dm(a, b).id();
        for (int i = 1; i <= 10; i++) service.sendMessage(a, cid, "m" + i, null);

        assertThat(service.getHistory(cid, b.id(), null, null, 4)).extracting(MessageResponse::seq)
                .containsExactly(10L, 9L, 8L, 7L);
        assertThat(service.getHistory(cid, b.id(), 7L, null, 3)).extracting(MessageResponse::seq)
                .containsExactly(6L, 5L, 4L);
        // Yeniden bağlanan istemci: son gördüğü 7 → eksikler artan sırayla
        assertThat(service.getHistory(cid, b.id(), null, 7L, 100)).extracting(MessageResponse::seq)
                .containsExactly(8L, 9L, 10L);
    }

    /** Güvenlik regresyonu (IDOR): katılımcı olmayan hiçbir işlem yapamaz ve sohbetin varlığını öğrenemez. */
    @Test
    void outsiderCannotReadWriteOrProbeConversation() {
        var a = newUser("a");
        var b = newUser("b");
        var mallory = newUser("mallory");
        String cid = dm(a, b).id();
        service.sendMessage(a, cid, "gizli", null);

        assertThatThrownBy(() -> service.getHistory(cid, mallory.id(), null, null, 10))
                .isInstanceOf(MessagingExceptions.NotFoundException.class);
        assertThatThrownBy(() -> service.sendMessage(mallory, cid, "sızma", null))
                .isInstanceOf(MessagingExceptions.NotFoundException.class);
        assertThatThrownBy(() -> service.markRead(cid, mallory.id(), 1L))
                .isInstanceOf(MessagingExceptions.NotFoundException.class);
        assertThatThrownBy(() -> service.getConversation(cid, mallory.id()))
                .isInstanceOf(MessagingExceptions.NotFoundException.class);
        // Var olmayan sohbet ile aynı yanıt
        assertThatThrownBy(() -> service.getConversation("0123456789abcdef01234567", mallory.id()))
                .isInstanceOf(MessagingExceptions.NotFoundException.class);
        assertThat(service.listConversations(mallory.id(), null, 50).items()).isEmpty();
        // Saldırgan seq'i ilerletemedi
        assertThat(service.getConversation(cid, a.id()).lastMessageSeq()).isEqualTo(1);
    }

    @Test
    void cannotCreateConversationsWithUnknownUsersOrOversizedGroups() {
        var a = newUser("a");
        assertThatThrownBy(() -> service.openDirect(a.id(), UUID.randomUUID()))
                .isInstanceOf(MessagingExceptions.UnknownUserException.class);
        assertThatThrownBy(() -> service.openDirect(a.id(), a.id()))
                .isInstanceOf(MessagingExceptions.BadRequestException.class);
        var b = newUser("b");
        assertThatThrownBy(() -> service.createGroup(a.id(), "g", Set.of(b.id(), UUID.randomUUID())))
                .isInstanceOf(MessagingExceptions.UnknownUserException.class);
        Set<UUID> many = new HashSet<>();
        for (int i = 0; i < 50; i++) many.add(newUser("u" + i).id());
        assertThatThrownBy(() -> service.createGroup(a.id(), "büyük", many))
                .isInstanceOf(MessagingExceptions.BadRequestException.class);
    }

    @Test
    void emptyDirectConversationIsHiddenFromTheOtherPartyUntilFirstMessage() {
        var a = newUser("a");
        var b = newUser("b");
        String cid = dm(a, b).id();
        assertThat(service.listConversations(a.id(), null, 50).items()).extracting(ConversationResponse::id).contains(cid);
        assertThat(service.listConversations(b.id(), null, 50).items()).extracting(ConversationResponse::id).doesNotContain(cid);
        service.sendMessage(a, cid, "selam", null);
        assertThat(service.listConversations(b.id(), null, 50).items()).extracting(ConversationResponse::id).contains(cid);
    }

    @Test
    void conversationListPagesWithStableCursor() {
        var me = newUser("me");
        List<String> created = new ArrayList<>();
        for (int i = 0; i < 7; i++) {
            var other = newUser("o" + i);
            String cid = dm(me, other).id();
            service.sendMessage(me, cid, "x", null);
            created.add(cid);
        }
        List<String> seen = new ArrayList<>();
        String cursor = null;
        do {
            var page = service.listConversations(me.id(), cursor, 3);
            page.items().forEach(c -> seen.add(c.id()));
            cursor = page.nextCursor();
        } while (cursor != null);
        assertThat(seen).containsExactlyElementsOf(created.reversed());
    }

    @Test
    void relayPublishesEachMessageWithDeterministicEventId() {
        var a = newUser("a");
        var b = newUser("b");
        String cid = dm(a, b).id();
        MessageResponse sent = service.sendMessage(a, cid, "olay", null);

        Properties props = new Properties();
        props.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers());
        props.put(ConsumerConfig.GROUP_ID_CONFIG, "it-" + UUID.randomUUID());
        props.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        props.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        props.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        String expectedEventId = MessageEventRelay.eventIdFor(sent.id()).toString();
        boolean found = false;
        try (var consumer = new KafkaConsumer<String, String>(props)) {
            consumer.subscribe(List.of("message.sent"));
            Instant deadline = Instant.now().plusSeconds(20);
            while (!found && Instant.now().isBefore(deadline)) {
                for (var record : consumer.poll(Duration.ofMillis(500))) {
                    if (record.value().contains(sent.id())) {
                        assertThat(record.key()).isEqualTo(cid);
                        assertThat(record.value()).contains(expectedEventId).contains(b.id().toString());
                        found = true;
                    }
                }
            }
        }
        assertThat(found).as("message.sent yayınlanmalı").isTrue();
        assertThat(mongo.findById(sent.id(), ChatMessage.class).isEventPublished()).isTrue();
    }

    @Test
    void rateLimiterBlocksFloodAcrossTransports() {
        var limiter = new SendRateLimiter(redis, Clock.systemUTC(), 5, Duration.ofSeconds(30));
        UUID user = UUID.randomUUID();
        for (int i = 0; i < 5; i++) limiter.check(user);
        assertThatThrownBy(() -> limiter.check(user)).isInstanceOf(MessagingExceptions.RateLimitedException.class);
        limiter.check(UUID.randomUUID()); // başka kullanıcı etkilenmez
    }

    /** Mevcut veriyi koruyan göç: seq öncesi sürümün belgeleri kayıpsız dönüştürülür. */
    @Test
    void legacyDataIsMigratedWithoutLoss() {
        // Gerçek yükseltme sırası: eski sürümde seq indeksi yoktu
        mongo.indexOps("chat_messages").dropIndex("conversation_seq_uq");
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        Document legacy = new Document("participantIds", List.of(a, b)).append("type", "DIRECT")
                .append("createdAt", new Date()).append("lastReadAt", Map.of()).append("version", 3L);
        mongo.insert(legacy, "conversations");
        String cid = legacy.getObjectId("_id").toHexString();
        for (int i = 0; i < 3; i++) {
            mongo.insert(new Document("conversationId", cid).append("senderId", a).append("content", "eski" + i)
                    .append("sentAt", new Date()), "chat_messages");
        }
        schema.run(null);

        assertThat(service.getHistory(cid, b, null, 0L, 10)).extracting(MessageResponse::seq).containsExactly(1L, 2L, 3L);
        var conversation = service.getConversation(cid, b);
        assertThat(conversation.lastMessageSeq()).isEqualTo(3);
        assertThat(conversation.unreadCount()).isZero();
        // Yeni mesaj sırayı devam ettirir
        assertThat(service.sendMessage(new AuthenticatedUser(a, "a"), cid, "yeni", null).seq()).isEqualTo(4);
    }
}
