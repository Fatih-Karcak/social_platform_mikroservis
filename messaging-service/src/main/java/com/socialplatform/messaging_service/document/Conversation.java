package com.socialplatform.messaging_service.document;

import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Sohbet. Sıralama ve okundu bilgisi sıra numaralarıyla (seq) tutulur:
 * <ul>
 *   <li>{@code lastSeq}: tahsis edilen son sıra numarası (atomik $inc)</li>
 *   <li>{@code lastMessageSeq}: kalıcı olarak yazılmış en yüksek mesaj sırası (önizleme ve okunmamış sayısı buna göre)</li>
 *   <li>{@code readSeq/deliveredSeq}: üye başına okundu/iletildi konumu → okunmamış = lastMessageSeq - readSeq (O(1))</li>
 * </ul>
 * Tüm güncellemeler MongoTemplate ile atomik operatörlerle yapılır (read-modify-write yok, @Version gereksiz).
 */
@Document(collection = "conversations")
public class Conversation {

    @Id
    private String id;
    private List<UUID> participantIds;
    private ConversationType type = ConversationType.DIRECT;
    private String groupName;
    /** DIRECT için sıralı katılımcı anahtarı; unique index ile iki kişi arasında tek sohbet garanti. */
    private String directKey;
    private UUID createdBy;
    private Instant createdAt = Instant.now();
    /** Liste sıralaması için; yeni sohbette oluşturulma anı (null sıralama sorunlarını önler). */
    private Instant lastMessageAt;
    private String lastMessagePreview;
    private UUID lastSenderId;
    private long lastSeq;
    private long lastMessageSeq;
    private Map<String, Long> readSeq = new HashMap<>();
    private Map<String, Long> deliveredSeq = new HashMap<>();

    public enum ConversationType { DIRECT, GROUP }

    protected Conversation() {}

    public static Conversation direct(UUID creator, UUID other) {
        Conversation c = base(creator, List.of(creator, other));
        c.type = ConversationType.DIRECT;
        c.directKey = directKey(creator, other);
        return c;
    }

    public static Conversation group(UUID creator, String name, Collection<UUID> participants) {
        Conversation c = base(creator, List.copyOf(new LinkedHashSet<>(participants)));
        c.type = ConversationType.GROUP;
        c.groupName = name;
        return c;
    }

    private static Conversation base(UUID creator, List<UUID> participants) {
        Conversation c = new Conversation();
        c.participantIds = participants;
        c.createdBy = creator;
        c.lastMessageAt = c.createdAt;
        return c;
    }

    public static String directKey(UUID a, UUID b) {
        return a.compareTo(b) <= 0 ? a + ":" + b : b + ":" + a;
    }

    public boolean hasParticipant(UUID userId) {
        return participantIds != null && participantIds.contains(userId);
    }

    public long readSeqOf(UUID userId) {
        return readSeq == null ? 0 : readSeq.getOrDefault(userId.toString(), 0L);
    }

    public long deliveredSeqOf(UUID userId) {
        return deliveredSeq == null ? 0 : deliveredSeq.getOrDefault(userId.toString(), 0L);
    }

    public long unreadFor(UUID userId) {
        return Math.max(0, lastMessageSeq - readSeqOf(userId));
    }

    public String getId() { return id; }
    public List<UUID> getParticipantIds() { return participantIds; }
    public ConversationType getType() { return type; }
    public String getGroupName() { return groupName; }
    public String getDirectKey() { return directKey; }
    public UUID getCreatedBy() { return createdBy; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getLastMessageAt() { return lastMessageAt; }
    public String getLastMessagePreview() { return lastMessagePreview; }
    public UUID getLastSenderId() { return lastSenderId; }
    public long getLastSeq() { return lastSeq; }
    public long getLastMessageSeq() { return lastMessageSeq; }
    public Map<String, Long> getReadSeq() { return readSeq == null ? Map.of() : readSeq; }
    public Map<String, Long> getDeliveredSeq() { return deliveredSeq == null ? Map.of() : deliveredSeq; }
}
