package com.socialplatform.user_service.event;

import java.time.Instant;
import java.util.UUID;

public record UserRegisteredEvent (
    UUID userId,
    String username,
    String email,
    Instant occuredAt

){
    public static UserRegisteredEvent of(UUID userId,String username,String email){
        return new UserRegisteredEvent(userId,username,email,Instant.now());

    }

}
