package com.socialplatform.messaging_service.config;

import org.bson.Document;
import org.bson.types.ObjectId;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.BulkOperations;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.index.Index;
import org.springframework.data.mongodb.core.index.IndexInfo;
import org.springframework.data.mongodb.core.index.PartialIndexFilter;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Component;

import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.springframework.data.mongodb.core.query.Criteria.where;
import static org.springframework.data.mongodb.core.query.Query.query;

/**
 * Şema yönetimi (Mongo'da Flyway'in karşılığı), açılışta idempotent olarak çalışır:
 * <ol>
 *   <li><b>Veri göçü:</b> sıra numarası (seq) öncesi sürümden kalan sohbet/mesajlara geriye dönük seq atanır
 *       (mevcut veri korunur; eski mesajlar okunmuş ve yayınlanmış sayılır)</li>
 *   <li><b>İndeksler:</b> göç tamamlandıktan sonra oluşturulur — aksi halde seq'siz eski belgeler unique
 *       indeksi bozardı</li>
 * </ol>
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class MongoSchemaInitializer implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(MongoSchemaInitializer.class);
    private final MongoTemplate mongo;

    public MongoSchemaInitializer(MongoTemplate mongo) {
        this.mongo = mongo;
    }

    @Override
    public void run(ApplicationArguments args) {
        backfillSequences();
        ensureIndexes();
    }

    void backfillSequences() {
        List<Document> legacy = mongo.find(query(where("lastSeq").exists(false)), Document.class, "conversations");
        for (Document conversation : legacy) {
            ObjectId id = conversation.getObjectId("_id");
            String cid = id.toHexString();
            List<Document> messages = mongo.find(query(where("conversationId").is(cid)).with(Sort.by("_id")),
                    Document.class, "chat_messages");
            long seq = 0;
            if (!messages.isEmpty()) {
                BulkOperations bulk = mongo.bulkOps(BulkOperations.BulkMode.ORDERED, "chat_messages");
                for (Document m : messages) {
                    bulk.updateOne(query(where("_id").is(m.get("_id"))),
                            new Update().set("seq", ++seq).set("eventPublished", true));
                }
                bulk.execute();
            }
            Map<String, Long> allRead = new HashMap<>();
            @SuppressWarnings("unchecked")
            List<Object> participants = (List<Object>) conversation.get("participantIds", List.class);
            if (participants != null) {
                for (Object p : participants) {
                    allRead.put(String.valueOf(p), seq);
                }
            }
            Date lastAt = conversation.getDate("lastMessageAt");
            Update update = new Update().set("lastSeq", seq).set("lastMessageSeq", seq)
                    .set("readSeq", allRead).set("deliveredSeq", allRead)
                    .set("lastMessageAt", lastAt != null ? lastAt : conversation.getDate("createdAt"))
                    .unset("lastReadAt").unset("version");
            if (participants != null && !participants.isEmpty()) {
                update.set("createdBy", participants.getFirst());
            }
            mongo.updateFirst(query(where("_id").is(id)), update, "conversations");
        }
        if (!legacy.isEmpty()) {
            log.info("Seq göçü: {} sohbet güncellendi", legacy.size());
        }
    }

    void ensureIndexes() {
        var conversations = mongo.indexOps("conversations");
        dropIfExists("conversations", "participant_recent_idx");
        conversations.createIndex(new Index().on("participantIds", Sort.Direction.ASC)
                .on("lastMessageAt", Sort.Direction.DESC).on("_id", Sort.Direction.DESC).named("participant_recent_v2"));
        conversations.createIndex(new Index().on("directKey", Sort.Direction.ASC).unique().sparse().named("directKey"));

        var messages = mongo.indexOps("chat_messages");
        dropIfExists("chat_messages", "conversation_id_idx");
        // Sıra garantisi + geçmiş/senkron sorguları
        messages.createIndex(new Index().on("conversationId", Sort.Direction.ASC).on("seq", Sort.Direction.ASC)
                .unique().named("conversation_seq_uq"));
        // İdempotent gönderim: aynı gönderenin aynı clientMessageId'si tek mesaj
        messages.createIndex(new Index().on("conversationId", Sort.Direction.ASC).on("senderId", Sort.Direction.ASC)
                .on("clientMessageId", Sort.Direction.ASC).unique()
                .partial(PartialIndexFilter.of(where("clientMessageId").type(2))).named("client_message_uq"));
        // Outbox relay: yalnızca yayınlanmamışlar (küçük, sıcak indeks)
        messages.createIndex(new Index().on("eventPublished", Sort.Direction.ASC).on("_id", Sort.Direction.ASC)
                .partial(PartialIndexFilter.of(where("eventPublished").is(false))).named("event_pending"));
    }

    private void dropIfExists(String collection, String name) {
        List<IndexInfo> infos = mongo.indexOps(collection).getIndexInfo();
        if (infos.stream().anyMatch(i -> name.equals(i.getName()))) {
            mongo.indexOps(collection).dropIndex(name);
        }
    }
}
