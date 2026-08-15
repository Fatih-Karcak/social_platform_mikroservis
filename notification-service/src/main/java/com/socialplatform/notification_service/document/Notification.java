package com.socialplatform.notification_service.document;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.index.CompoundIndexes;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;
import java.util.UUID;

@Document(collection = "notifications")
@CompoundIndexes({
        @CompoundIndex(name = "recipient_time_idx", def = "{'recipientId': 1, 'createdAt': -1}")
})
public class Notification {
@Id
    private String Id;
private UUID recipientId;
private NotificationType type;
private String message;
private String actorUsername;   //  bildirimi tetikleyen kullanıcı (beğenen, yorum yapan vb.)
private String referenceId;     // ilgili postId, conversationId vb.
private boolean read=false;
private Instant createdAt=Instant.now();

public enum NotificationType {
    USER_WELCOME,POST_LIKED,POST_COMMENTED,NEW_MESSAGE

}

protected  Notification(){

}

public Notification(UUID recipientId,NotificationType type,String message,String actorUsername,String referenceId){
    this.recipientId = recipientId;
    this.type = type;
    this.message = message;
    this.actorUsername = actorUsername;
    this.referenceId = referenceId;
}

public String getId(){return Id;}
public UUID getRecipientId(){
    return recipientId;
}
public NotificationType getNotificationType(){return type;}
public String getMessage(){return message;}
    public String getActorUsername(){return actorUsername;}
    public String getReferenceId(){return referenceId;}
    public boolean isRead(){return this.read;}
    public void markAsRead(){this.read=true;}
    public Instant getCreatedAt(){return  createdAt;}





}
