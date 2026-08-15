package com.socialplatform.messaging_service.event;

import org.slf4j.LoggerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;
import org.slf4j.Logger;



@Component
public class MessageEventPublisher {
    private static final Logger log = LoggerFactory.getLogger(MessageEventPublisher.class);
    private static final String TOPIC = "message.sent";

    private final KafkaTemplate<String, Object> kafkaTemplate;

    public MessageEventPublisher(KafkaTemplate<String,Object> kafkaTemplate){
    this.kafkaTemplate=kafkaTemplate;
    }

    public void publish(MessageSentEvent event){
        kafkaTemplate.send(TOPIC, event.conversationId(),event)
                .whenComplete((result,ex)->{
                    if(ex!=null)
                    log.error("message.sent yayınlanamadı, messageId={}",event.messageId(),ex);
                    else
                        log.info("message.sent yayınlandı, messageId={}",event.messageId());

                }
    );




    }




}
