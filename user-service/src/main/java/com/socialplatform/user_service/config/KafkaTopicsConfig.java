package com.socialplatform.user_service.config;

import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.common.config.TopicConfig;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;

/**
 * Bu servisin sahibi olduğu topic'ler (KafkaAdmin açılışta oluşturur; {@code modify-topic-configs} ile
 * otomatik oluşturulmuş bir topic'in ayarları da düzeltilir).
 * <p>{@code user.registered} sıkıştırılmıştır (compact, anahtar = userId): messaging-service kullanıcı dizinini
 * sıfırdan kurarken eski kayıtların süre dolumuyla silinmemesi gerekir. Varsayılan 7 günlük saklama ile
 * bir haftadan eski kullanıcılar yeniden kurulan dizinde "bilinmeyen" olurdu.
 */
@Configuration
public class KafkaTopicsConfig {

    @Value("${kafka.topics.partitions:3}")
    private int partitions;

    @Value("${kafka.topics.replicas:1}")
    private int replicas;

    @Bean
    public NewTopic userRegisteredTopic() {
        return TopicBuilder.name("user.registered").partitions(partitions).replicas(replicas)
                .config(TopicConfig.CLEANUP_POLICY_CONFIG, TopicConfig.CLEANUP_POLICY_COMPACT)
                .build();
    }

    /** Takip/bırakma olayları; anahtar takip edilen kullanıcı (bölüm içi sıra). */
    @Bean
    public NewTopic userFollowsTopic() {
        return TopicBuilder.name("user.follows").partitions(partitions).replicas(replicas).build();
    }
}
