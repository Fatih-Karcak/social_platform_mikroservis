package com.socialplatform.messaging_service.service;

import com.socialplatform.common.realtime.RealtimeFanout;
import com.socialplatform.common.security.AuthenticatedUser;
import com.socialplatform.messaging_service.document.ChatMessage;
import com.socialplatform.messaging_service.document.Conversation;
import com.socialplatform.messaging_service.document.KnownUser;
import com.socialplatform.messaging_service.dto.MessagingDtos.ConversationEvent;
import com.socialplatform.messaging_service.dto.MessagingDtos.ConversationPage;
import com.socialplatform.messaging_service.dto.MessagingDtos.ConversationResponse;
import com.socialplatform.messaging_service.dto.MessagingDtos.MessageEvent;
import com.socialplatform.messaging_service.dto.MessagingDtos.MessageResponse;
import com.socialplatform.messaging_service.dto.MessagingDtos.ReceiptEvent;
import com.socialplatform.messaging_service.exception.MessagingExceptions.BadRequestException;
import com.socialplatform.messaging_service.exception.MessagingExceptions.NotFoundException;
import com.socialplatform.messaging_service.exception.MessagingExceptions.UnknownUserException;
import org.bson.types.ObjectId;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static com.socialplatform.messaging_service.dto.MessagingDtos.MAX_CONTENT;
import static com.socialplatform.messaging_service.dto.MessagingDtos.MAX_GROUP_SIZE;
import static org.springframework.data.mongodb.core.query.Criteria.where;
import static org.springframework.data.mongodb.core.query.Query.query;

/**
 * Mesajlaşma çekirdeği. Garantiler:
 * <ul>
 *   <li><b>Sıra:</b> her mesaj sohbet içinde tekil, artan {@code seq} alır (atomik $inc + unique index).
 *       Zaman damgası/ObjectId sıralaması çoklu instance'ta monoton değildir; seq kesindir.</li>
 *   <li><b>Tam bir kez kayıt:</b> aynı {@code clientMessageId} ile tekrar/eşzamanlı gönderim tek mesaj üretir
 *       (unique partial index; önceden kontrol-sonra-ekle yarışına açıktı).</li>
 *   <li><b>Kalıcılık önce:</b> mesaj veritabanına yazıldıktan sonra anlık iletilir; çevrimdışı/bağlantısı kopan
 *       istemci {@code after=seq} ile eksiklerini çeker (anlık iletim en-fazla-bir-kez, senkron tam).</li>
 *   <li><b>Yetki:</b> her işlemde katılımcılık sorgunun KENDİSİNDE kontrol edilir (TOCTOU yok);
 *       katılımcı olmayan için sohbet "yok" sayılır.</li>
 * </ul>
 */
@Service
public class MessagingService {

    public static final int MAX_PAGE = 100;
    public static final int MAX_CONVERSATION_PAGE = 50;
    public static final String USER_QUEUE = "/queue/messages";

    private final MongoTemplate mongo;
    private final RealtimeFanout fanout;
    private final SendRateLimiter rateLimiter;

    public MessagingService(MongoTemplate mongo, RealtimeFanout fanout, SendRateLimiter rateLimiter) {
        this.mongo = mongo;
        this.fanout = fanout;
        this.rateLimiter = rateLimiter;
    }

    // ------------------------------------------------------------------ gönderim

    public MessageResponse sendMessage(AuthenticatedUser sender, String conversationId, String rawContent,
                                       String clientMessageId) {
        ObjectId cid = parseId(conversationId);
        String content = rawContent == null ? "" : rawContent.strip();
        if (content.isEmpty() || content.length() > MAX_CONTENT) {
            throw new BadRequestException("Mesaj 1-" + MAX_CONTENT + " karakter olmalı");
        }
        String clientId = clientMessageId == null || clientMessageId.isBlank() ? null : clientMessageId;

        // Yeniden gönderim (ör. ACK kaybolduğu için): mevcut mesaj döner, kota harcanmaz
        if (clientId != null) {
            ChatMessage existing = findByClientId(conversationId, sender.id(), clientId);
            if (existing != null) {
                MessageResponse response = toResponse(existing);
                fanout.sendToUsers(List.of(sender.id()), USER_QUEUE, new MessageEvent(response));
                return response;
            }
        }
        rateLimiter.check(sender.id());

        // Sıra tahsisi ve yetki kontrolü TEK atomik işlemde
        Conversation conversation = mongo.findAndModify(
                query(where("id").is(cid).and("participantIds").is(sender.id())),
                new Update().inc("lastSeq", 1),
                FindAndModifyOptions.options().returnNew(true), Conversation.class);
        if (conversation == null) {
            throw new NotFoundException("Sohbet bulunamadı");
        }
        long seq = conversation.getLastSeq();
        List<UUID> recipients = conversation.getParticipantIds().stream()
                .filter(id -> !id.equals(sender.id())).toList();

        ChatMessage message;
        try {
            message = mongo.insert(new ChatMessage(conversationId, seq, sender.id(), sender.username(), content,
                    clientId, recipients));
        } catch (DuplicateKeyException race) {
            // Aynı clientMessageId ile eşzamanlı iki gönderim: kazanan döner (tahsis edilen seq boşluk bırakır)
            ChatMessage winner = clientId == null ? null : findByClientId(conversationId, sender.id(), clientId);
            if (winner == null) {
                throw race;
            }
            return toResponse(winner);
        }

        // Önizleme yalnızca daha yeni bir mesaj yazılmamışsa güncellenir: eşzamanlı gönderimlerde en yüksek seq kazanır
        mongo.updateFirst(query(where("id").is(cid).and("lastMessageSeq").lt(seq)),
                new Update().set("lastMessageSeq", seq).set("lastMessageAt", message.getSentAt())
                        .set("lastMessagePreview", preview(content)).set("lastSenderId", sender.id()),
                Conversation.class);
        // Gönderen kendi mesajını okumuş ve almış sayılır
        mongo.updateFirst(query(where("id").is(cid)),
                new Update().max("readSeq." + sender.id(), seq).max("deliveredSeq." + sender.id(), seq),
                Conversation.class);

        MessageResponse response = toResponse(message);
        // Gönderen dahil: kullanıcının diğer cihaz/sekmeleri de senkron kalır
        fanout.sendToUsers(conversation.getParticipantIds(), USER_QUEUE, new MessageEvent(response));
        return response;
    }

    // ------------------------------------------------------------------ okuma

    /**
     * @param before bu sıradan ÖNCEKİ mesajlar (yeniden eskiye) — geçmişte geriye kaydırma
     * @param after  bu sıradan SONRAKİ mesajlar (eskiden yeniye) — yeniden bağlanınca eksikleri senkronlama
     */
    public List<MessageResponse> getHistory(String conversationId, UUID userId, Long before, Long after, int limit) {
        requireParticipant(conversationId, userId);
        int size = Math.max(1, Math.min(limit, MAX_PAGE));
        Criteria criteria = where("conversationId").is(conversationId);
        Sort sort;
        if (after != null) {
            criteria = criteria.and("seq").gt(after);
            sort = Sort.by(Sort.Direction.ASC, "seq");
        } else {
            if (before != null) {
                criteria = criteria.and("seq").lt(before);
            }
            sort = Sort.by(Sort.Direction.DESC, "seq");
        }
        return mongo.find(query(criteria).with(sort).limit(size), ChatMessage.class)
                .stream().map(MessagingService::toResponse).toList();
    }

    public ConversationPage listConversations(UUID userId, String cursor, int limit) {
        int size = Math.max(1, Math.min(limit, MAX_CONVERSATION_PAGE));
        // Henüz mesaj yazılmamış birebir sohbet yalnızca açan kişide görünür
        Criteria visible = new Criteria().orOperator(
                where("lastMessageSeq").gt(0), where("createdBy").is(userId),
                where("type").is(Conversation.ConversationType.GROUP));
        Criteria criteria = new Criteria().andOperator(where("participantIds").is(userId), visible);
        if (cursor != null && !cursor.isBlank()) {
            Cursor c = Cursor.decode(cursor);
            criteria = new Criteria().andOperator(criteria, new Criteria().orOperator(
                    where("lastMessageAt").lt(c.at()),
                    new Criteria().andOperator(where("lastMessageAt").is(c.at()), where("id").lt(c.id()))));
        }
        List<Conversation> page = mongo.find(query(criteria)
                .with(Sort.by(Sort.Order.desc("lastMessageAt"), Sort.Order.desc("id"))).limit(size + 1), Conversation.class);
        boolean hasMore = page.size() > size;
        List<Conversation> items = hasMore ? page.subList(0, size) : page;
        String next = hasMore ? new Cursor(items.getLast().getLastMessageAt(), new ObjectId(items.getLast().getId())).encode() : null;
        return new ConversationPage(items.stream().map(c -> toResponse(c, userId)).toList(), next);
    }

    public ConversationResponse getConversation(String conversationId, UUID userId) {
        return toResponse(requireParticipant(conversationId, userId), userId);
    }

    // ------------------------------------------------------------------ oluşturma

    /** Get-or-create: iki kişi arasında tek bir DIRECT sohbet olur (unique directKey). */
    public ConversationResponse openDirect(UUID me, UUID other) {
        if (me.equals(other)) {
            throw new BadRequestException("Kendinizle sohbet başlatamazsınız");
        }
        requireKnownUsers(Set.of(other));
        String key = Conversation.directKey(me, other);
        Conversation existing = mongo.findOne(query(where("directKey").is(key)), Conversation.class);
        if (existing != null) {
            return toResponse(existing, me);
        }
        try {
            return toResponse(mongo.insert(Conversation.direct(me, other)), me);
        } catch (DuplicateKeyException race) {
            return toResponse(mongo.findOne(query(where("directKey").is(key)), Conversation.class), me);
        }
    }

    public ConversationResponse createGroup(UUID creator, String name, Set<UUID> participantIds) {
        Set<UUID> all = new LinkedHashSet<>();
        all.add(creator);
        all.addAll(participantIds);
        if (all.size() < 3) {
            throw new BadRequestException("Grup en az 3 kişiden oluşmalı");
        }
        if (all.size() > MAX_GROUP_SIZE) {
            throw new BadRequestException("Grup en fazla " + MAX_GROUP_SIZE + " kişi olabilir");
        }
        String cleanName = name == null ? "" : name.strip();
        if (cleanName.isEmpty()) {
            throw new BadRequestException("Grup adı gerekli");
        }
        Set<UUID> others = new LinkedHashSet<>(all);
        others.remove(creator);
        requireKnownUsers(others);
        Conversation group = mongo.insert(Conversation.group(creator, cleanName, all));
        fanout.sendToUsers(group.getParticipantIds(), USER_QUEUE, new ConversationEvent(group.getId()));
        return toResponse(group, creator);
    }

    // ------------------------------------------------------------------ alındı / okundu

    public void markRead(String conversationId, UUID userId, Long seq) {
        Conversation c = requireParticipant(conversationId, userId);
        long target = seq == null ? c.getLastMessageSeq() : Math.min(seq, c.getLastMessageSeq());
        advance(c, userId, target, true);
    }

    public void markDelivered(String conversationId, UUID userId, long seq) {
        Conversation c = requireParticipant(conversationId, userId);
        advance(c, userId, Math.min(seq, c.getLastMessageSeq()), false);
    }

    /** Konumlar yalnızca ileri gider ($max); değişiklik olduysa diğer üyelere bildirilir. */
    private void advance(Conversation c, UUID userId, long target, boolean read) {
        if (target <= 0) {
            return;
        }
        String field = (read ? "readSeq." : "deliveredSeq.") + userId;
        Update update = new Update().max("deliveredSeq." + userId, target);
        if (read) {
            update.max("readSeq." + userId, target);
        }
        Conversation updated = mongo.findAndModify(
                query(where("id").is(new ObjectId(c.getId())).and("participantIds").is(userId)
                        .orOperator(where(field).lt(target), where(field).exists(false))),
                update, FindAndModifyOptions.options().returnNew(true), Conversation.class);
        if (updated != null) {
            fanout.sendToUsers(updated.getParticipantIds(), USER_QUEUE, new ReceiptEvent(updated.getId(), userId,
                    updated.readSeqOf(userId), updated.deliveredSeqOf(userId)));
        }
    }

    // ------------------------------------------------------------------ yardımcılar

    /** Katılımcı değilse de "bulunamadı" denir: sohbetin varlığı sızdırılmaz. */
    Conversation requireParticipant(String conversationId, UUID userId) {
        Conversation c = mongo.findOne(query(where("id").is(parseId(conversationId)).and("participantIds").is(userId)),
                Conversation.class);
        if (c == null) {
            throw new NotFoundException("Sohbet bulunamadı");
        }
        return c;
    }

    private void requireKnownUsers(Collection<UUID> ids) {
        long found = mongo.count(query(where("id").in(ids)), KnownUser.class);
        if (found != ids.size()) {
            throw new UnknownUserException();
        }
    }

    private ChatMessage findByClientId(String conversationId, UUID senderId, String clientId) {
        return mongo.findOne(query(where("conversationId").is(conversationId).and("senderId").is(senderId)
                .and("clientMessageId").is(clientId)), ChatMessage.class);
    }

    private static ObjectId parseId(String id) {
        if (id == null || !ObjectId.isValid(id)) {
            throw new NotFoundException("Sohbet bulunamadı");
        }
        return new ObjectId(id);
    }

    static String preview(String content) {
        return content.length() > 100 ? content.substring(0, 100) + "…" : content;
    }

    static MessageResponse toResponse(ChatMessage m) {
        return new MessageResponse(m.getId(), m.getConversationId(), m.getSeq(), m.getSenderId(),
                m.getSenderUsername(), m.getContent(), m.getSentAt(), m.getClientMessageId());
    }

    static ConversationResponse toResponse(Conversation c, UUID viewer) {
        return new ConversationResponse(c.getId(), c.getType().name(), c.getGroupName(), c.getParticipantIds(),
                c.getCreatedAt(), c.getLastMessageAt(), c.getLastMessagePreview(), c.getLastSenderId(),
                c.getLastMessageSeq(), c.unreadFor(viewer), toUuidMap(c.getReadSeq()), toUuidMap(c.getDeliveredSeq()));
    }

    private static Map<UUID, Long> toUuidMap(Map<String, Long> source) {
        Map<UUID, Long> out = new LinkedHashMap<>();
        source.forEach((k, v) -> out.put(UUID.fromString(k), v));
        return out;
    }

    /** Sohbet listesi keyset cursor'ı: (lastMessageAt, id). */
    record Cursor(Instant at, ObjectId id) {
        String encode() {
            return Base64.getUrlEncoder().withoutPadding()
                    .encodeToString((at.toEpochMilli() + ":" + id.toHexString()).getBytes(StandardCharsets.UTF_8));
        }

        static Cursor decode(String raw) {
            try {
                String[] parts = new String(Base64.getUrlDecoder().decode(raw), StandardCharsets.UTF_8).split(":", 2);
                return new Cursor(Instant.ofEpochMilli(Long.parseLong(parts[0])), new ObjectId(parts[1]));
            } catch (RuntimeException e) {
                throw new BadRequestException("Geçersiz cursor");
            }
        }
    }
}
