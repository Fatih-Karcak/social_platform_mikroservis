package com.socialplatform.messaging_service.event;

import com.socialplatform.messaging_service.document.ChatMessage;
import org.bson.Document;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.springframework.data.mongodb.core.query.Criteria.where;
import static org.springframework.data.mongodb.core.query.Query.query;

/**
 * Gömülü outbox relay'i: {@code eventPublished=false} mesajları {@code message.sent} olarak yayınlar.
 * <ul>
 *   <li>Kiralama (lease) belgesiyle aynı anda tek instance yayınlar; kiracı ölürse süre dolunca başkası devralır</li>
 *   <li>eventId mesaj id'sinden deterministik türetilir: tekrar yayın aynı eventId'yi taşır, tüketici tekilleştirir</li>
 * </ul>
 */
@Component
public class MessageEventRelay {

    static final String LOCK_ID = "message-event-relay";
    private static final Logger log = LoggerFactory.getLogger(MessageEventRelay.class);
    private static final Duration LEASE = Duration.ofSeconds(15);

    private final MongoTemplate mongo;
    private final KafkaTemplate<String, Object> kafka;
    private final Clock clock;
    private final String instanceId = UUID.randomUUID().toString();

    public MessageEventRelay(MongoTemplate mongo, KafkaTemplate<String, Object> kafka, Clock clock) {
        this.mongo = mongo;
        this.kafka = kafka;
        this.clock = clock;
    }

    public static UUID eventIdFor(String messageId) {
        return UUID.nameUUIDFromBytes(("message.sent:" + messageId).getBytes(StandardCharsets.UTF_8));
    }

    @Scheduled(fixedDelayString = "${messaging.relay.interval-ms:250}", initialDelay = 3_000)
    public void relay() {
        for (int round = 0; round < 20 && acquireLease(); round++) {
            if (relayBatch(200) < 200) {
                return;
            }
        }
    }

    int relayBatch(int batchSize) {
        List<ChatMessage> pending = mongo.find(query(where("eventPublished").is(false))
                .with(Sort.by("id")).limit(batchSize), ChatMessage.class);
        if (pending.isEmpty()) {
            return 0;
        }
        List<CompletableFuture<SendResult<String, Object>>> futures = new ArrayList<>(pending.size());
        for (ChatMessage m : pending) {
            futures.add(kafka.send("message.sent", m.getConversationId(), new MessageSentEvent(eventIdFor(m.getId()),
                    m.getId(), m.getConversationId(), m.getSenderId(), m.getSenderUsername(), m.getRecipientIds(),
                    preview(m.getContent()), m.getSentAt())));
        }
        List<String> done = new ArrayList<>(pending.size());
        for (int i = 0; i < pending.size(); i++) {
            try {
                futures.get(i).get(15, TimeUnit.SECONDS);
                done.add(pending.get(i).getId());
            } catch (Exception e) {
                if (e instanceof InterruptedException) {
                    Thread.currentThread().interrupt();
                }
                log.warn("message.sent yayınlanamadı, tekrar denenecek: messageId={} ({})",
                        pending.get(i).getId(), e.toString());
                break;
            }
        }
        if (!done.isEmpty()) {
            mongo.updateMulti(query(where("id").in(done)), new Update().set("eventPublished", true), ChatMessage.class);
        }
        return done.size();
    }

    boolean acquireLease() {
        Instant now = clock.instant();
        try {
            Document lease = mongo.findAndModify(
                    query(new Criteria().andOperator(where("_id").is(LOCK_ID),
                            new Criteria().orOperator(where("until").lt(now), where("owner").is(instanceId)))),
                    new Update().set("owner", instanceId).set("until", now.plus(LEASE)),
                    FindAndModifyOptions.options().upsert(true).returnNew(true), Document.class, "locks");
            return lease != null && instanceId.equals(lease.getString("owner"));
        } catch (DuplicateKeyException heldByOther) {
            return false;
        }
    }

    private static String preview(String content) {
        return content.length() > 100 ? content.substring(0, 100) + "…" : content;
    }
}
