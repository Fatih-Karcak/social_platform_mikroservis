package com.socialplatform.user_service.event;

import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Component
public class UserEventListener {

    private final UserEventPublisher publisher;

    private UserEventListener(UserEventPublisher publisher){
        this.publisher=publisher;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onUserRegistered(UserRegisteredEvent event) {
        publisher.publishUserRegistered(event);
    }




}
