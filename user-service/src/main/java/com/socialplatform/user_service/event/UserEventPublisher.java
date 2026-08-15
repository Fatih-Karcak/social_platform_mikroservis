package com.socialplatform.user_service.event;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

@Component
public class UserEventPublisher {

    private static final Logger log = LoggerFactory.getLogger(UserEventPublisher.class);
    private static final String TOPIC = "user.registered";
    private final KafkaTemplate<String, Object> kafkaTemplate;


    public UserEventPublisher(KafkaTemplate<String, Object> kafkaTemplate) {
        this.kafkaTemplate = kafkaTemplate;
    }

    public void publishUserRegistered(UserRegisteredEvent event) {
        kafkaTemplate.send(TOPIC, event.userId().toString(), event)
                .whenComplete((result, ex) -> {
                    if (ex != null) {
                        log.error("user.registered yayınlanamadı, userId={}", event.userId(), ex);
                    } else {
                        log.info("user.registered yayınlandı, userId={}, offset={}",
                                event.userId(), result.getRecordMetadata().offset());
                    }
                });
    }

}
