package com.socialplatform.messaging_service.document;

import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Document(collection = "conversations")
public class Conversation {      // : sohbet

@Id
    private String id;

private List<UUID> participantIds;   // katılımcı kimlikleri
private ConversationType type = ConversationType.DIRECT;  // 2 kişi veya grup arasındamı
private String groupName;                                              //  SADECE GRUP TİPİNDE KULLANILIR
    private Instant createdAt=Instant.now();        // sohbetin oluşma zamanı
    private Instant lastMessageAt;                  // son mesajın gönderilme zamanı

    public enum ConversationType{DIRECT,GROUP}
    protected Conversation(){}

    public Conversation(List<UUID> participantIds,ConversationType type){
        this.participantIds=participantIds;
        this.type=type;
    }
    public String getId(){ return id;    }
    public List<UUID> getParticipantIds(){return participantIds;}
    public ConversationType getType(){ return type; }
    public String getGroupName(){ return groupName;}
    public void setGroupName(String groupName){this.groupName=groupName;}
    public Instant getCreatedAt(){return createdAt;}
    public Instant getLastMessageAt(){return lastMessageAt;}

    public void setLastMessageAt(Instant lastMessageAt) {
        this.lastMessageAt = lastMessageAt;
    }
}
