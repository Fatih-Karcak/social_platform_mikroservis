package com.socialplatform.notification_service.config;

import com.socialplatform.common.kafka.KafkaDeadLetterSupport;
import com.socialplatform.notification_service.dto.event.Events;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.annotation.EnableKafka;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.support.serializer.ErrorHandlingDeserializer;
import org.springframework.kafka.support.serializer.JacksonJsonDeserializer;

import java.util.HashMap;
import java.util.Map;

@Configuration
@EnableKafka
public class KafkaConsumerConfig {

    @Value("${spring.kafka.bootstrap-servers}")
    private String bootstrapServers;

    @Bean
    public ConsumerFactory<String, Object> consumerFactory() {
        Map<String, Object> config = new HashMap<>();
        config.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers);
        config.put(ConsumerConfig.GROUP_ID_CONFIG, "notification-service");
        config.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        config.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, ErrorHandlingDeserializer.class);
        config.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, ErrorHandlingDeserializer.class);
        config.put(ErrorHandlingDeserializer.KEY_DESERIALIZER_CLASS, StringDeserializer.class);
        config.put(ErrorHandlingDeserializer.VALUE_DESERIALIZER_CLASS, JacksonJsonDeserializer.class);
        // Yalnızca kendi event paketimiz: header'dan gelen keyfi sınıf adları deserialize edilmez
        config.put(JacksonJsonDeserializer.TRUSTED_PACKAGES, Events.class.getPackageName());
        config.put(JacksonJsonDeserializer.TYPE_MAPPINGS, String.join(",",
                "userRegistered:" + Events.UserRegisteredEvent.class.getName(),
                "userFollowed:" + Events.UserFollowedEvent.class.getName(),
                "userUnfollowed:" + Events.UserUnfollowedEvent.class.getName(),
                "postLiked:" + Events.PostLikedEvent.class.getName(),
                "postCommented:" + Events.PostCommentedEvent.class.getName()));
        return new DefaultKafkaConsumerFactory<>(config);
    }

    /** Önceden başarısız olaylar loglanıp atlanıyordu (sessiz kayıp); artık denemeler tükenince DLT'ye gider. */
    @Bean
    public ConcurrentKafkaListenerContainerFactory<String, Object> kafkaListenerContainerFactory(
            ConsumerFactory<String, Object> consumerFactory) {
        var factory = new ConcurrentKafkaListenerContainerFactory<String, Object>();
        factory.setConsumerFactory(consumerFactory);
        factory.setCommonErrorHandler(KafkaDeadLetterSupport.errorHandler(bootstrapServers));
        return factory;
    }
}
