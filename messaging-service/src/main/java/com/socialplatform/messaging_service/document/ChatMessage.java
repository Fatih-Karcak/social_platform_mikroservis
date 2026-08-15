package com.socialplatform.messaging_service.document;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.index.CompoundIndexes;
import org.springframework.data.mongodb.core.mapping.Document;

import java.awt.*;
import java.time.Instant;
import java.util.UUID;

@Document(collection = "chat_messages")
@CompoundIndexes({
        @CompoundIndex(name = "conversation_time_idx", def = "{'conversationId': 1, 'sentAt': -1}")
})
public class ChatMessage {
    @Id
    private String id;
    private String conversationId;  // SOHBET ID'Sİ
    private UUID senderId;          // GÖNDERİCİNİN ID'Sİ
    private String senderUsername;      // GÖNDERİCİNİN KULLANICI ADI
    private String content;             //   MESAJIN İÇERİĞİ NE YAZDIĞI
    private MessageType type= MessageType.TEXT;
    private Instant sentAt = Instant.now();     // GÖNDERİLME ZAMANI
    private boolean delivered = false;      // TESLİM EDİLME
    private boolean read= false;            // OKUNMA

    public enum MessageType { TEXT, IMAGE, SYSTEM }

    protected ChatMessage() {}

    public ChatMessage(String conversationId,UUID senderId,String senderUsername,String content){
    this.conversationId=conversationId;
    this.senderId=senderId;
    this.senderUsername=senderUsername;
    this.content=content;
    }
    public String getId() { return id; }
    public String getConversationId() { return conversationId; }
    public UUID getSenderId() { return senderId; }
    public String getSenderUsername() { return senderUsername; }
    public String getContent() { return content; }
    public MessageType getType() { return type; }
    public void setType(MessageType type) { this.type = type; }
    public Instant getSentAt() { return sentAt; }
    public boolean isDelivered() { return delivered; }
    public void setDelivered(boolean delivered) { this.delivered = delivered; }
    public boolean isRead() { return read; }
    public void setRead(boolean read) { this.read = read; }






}
