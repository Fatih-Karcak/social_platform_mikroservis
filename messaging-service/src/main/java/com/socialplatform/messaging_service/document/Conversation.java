package com.socialplatform.messaging_service.document;

import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.Version;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;
import java.util.*;

@Document(collection = "conversations")
@CompoundIndex(name = "participant_recent_idx", def = "{'participantIds': 1, 'lastMessageAt': -1}")
public class Conversation {

    @Id
    private String id;

    private List<UUID> participantIds;

    private ConversationType type = ConversationType.DIRECT;

    private String groupName;

    /**
     * Birebir sohbetler için sıralı katılımcı anahtarı; unique index sayesinde aynı iki kişi
     * arasında yalnızca tek DIRECT sohbet oluşabilir (eşzamanlı isteklerde bile).
     */
    @Indexed(unique = true, sparse = true)
    private String directKey;

    private Instant createdAt = Instant.now();

    private Instant lastMessageAt;

    private String lastMessagePreview;

    /** userId → son okunan zaman (okundu bilgisi ve okunmamış sayısı için). */
    private Map<String, Instant> lastReadAt = new HashMap<>();

    @Version
    private Long version;

    public enum ConversationType { DIRECT, GROUP }

    protected Conversation() {}

    public static Conversation direct(UUID a, UUID b) {
        Conversation c = new Conversation();
        c.type = ConversationType.DIRECT;
        c.participantIds = List.of(a, b);
        c.directKey = directKey(a, b);
        return c;
    }

    public static Conversation group(String name, Collection<UUID> participants) {
        Conversation c = new Conversation();
        c.type = ConversationType.GROUP;
        c.groupName = name;
        c.participantIds = List.copyOf(new LinkedHashSet<>(participants));
        return c;
    }

    public static String directKey(UUID a, UUID b) {
        return a.compareTo(b) <= 0 ? a + ":" + b : b + ":" + a;
    }

    public boolean hasParticipant(UUID userId) {
        return participantIds != null && participantIds.contains(userId);
    }

    public void onMessage(Instant at, String preview) {
        this.lastMessageAt = at;
        this.lastMessagePreview = preview;
    }

    public void markRead(UUID userId, Instant at) {
        lastReadAt.merge(userId.toString(), at, (old, neu) -> neu.isAfter(old) ? neu : old);
    }

    public String getId() { return id; }
    public List<UUID> getParticipantIds() { return participantIds; }
    public ConversationType getType() { return type; }
    public String getGroupName() { return groupName; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getLastMessageAt() { return lastMessageAt; }
    public String getLastMessagePreview() { return lastMessagePreview; }
    public Instant getLastReadAt(UUID userId) { return lastReadAt.get(userId.toString()); }
}
