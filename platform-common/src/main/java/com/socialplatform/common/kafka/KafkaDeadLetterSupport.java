package com.socialplatform.common.kafka;

import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.serialization.ByteArraySerializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaOperations;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.support.serializer.JacksonJsonSerializer;
import org.springframework.util.backoff.ExponentialBackOff;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Tüketici hata politikası: üstel geri çekilmeyle birkaç deneme, sonra kayıt {@code <topic>.DLT}'ye taşınır.
 * Önceden başarısız olay loglanıp ATLANIYORDU (sessiz veri kaybı). Artık:
 * <ul>
 *   <li>Bozuk (deserialize edilemeyen) kayıtlar beklemeden, ham baytlarıyla DLT'ye gider (poison pill partition'ı tıkamaz)</li>
 *   <li>Geçici hatalar (DB kesintisi vb.) tekrar denenir; tükenirse DLT'de hata başlıklarıyla saklanır
 *       ve düzeltme sonrası yeniden oynatılabilir (bkz. docs/operations.md)</li>
 * </ul>
 */
public final class KafkaDeadLetterSupport {

    private static final Logger log = LoggerFactory.getLogger(KafkaDeadLetterSupport.class);

    public static final String DLT_SUFFIX = ".DLT";

    private KafkaDeadLetterSupport() {}

    public static DefaultErrorHandler errorHandler(String bootstrapServers) {
        Map<Class<?>, KafkaOperations<?, ?>> templates = new LinkedHashMap<>();
        templates.put(byte[].class, template(bootstrapServers, ByteArraySerializer.class));
        templates.put(Object.class, template(bootstrapServers, JacksonJsonSerializer.class));
        // Hedef adı açıkça "<topic>.DLT": kütüphane varsayılanı sürümler arasında değişebilir (4.x'te "-dlt").
        // Bölüm -1: DLT'nin bölüm sayısı kaynak topic'ten az olsa da yayın başarısız olmaz (anahtara göre seçilir).
        var recoverer = new DeadLetterPublishingRecoverer(templates,
                (record, ex) -> new TopicPartition(record.topic() + DLT_SUFFIX, -1));
        recoverer.setLogRecoveryRecord(true);

        var backOff = new ExponentialBackOff(500, 2.0);
        backOff.setMaxElapsedTime(15_000);
        var handler = new DefaultErrorHandler((record, ex) -> {
            log.error("Olay işlenemedi, DLT'ye taşınıyor: topic={} partition={} offset={}",
                    record.topic(), record.partition(), record.offset(), ex);
            recoverer.accept(record, ex);
        }, backOff);
        handler.addNotRetryableExceptions(IllegalArgumentException.class, NullPointerException.class,
                ClassCastException.class);
        return handler;
    }

    private static KafkaTemplate<Object, Object> template(String bootstrapServers, Class<?> valueSerializer) {
        Map<String, Object> config = new LinkedHashMap<>();
        config.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers);
        config.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        config.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, valueSerializer);
        config.put(ProducerConfig.ACKS_CONFIG, "all");
        config.put(ProducerConfig.ENABLE_IDEMPOTENCE_CONFIG, true);
        return new KafkaTemplate<>(new DefaultKafkaProducerFactory<>(config));
    }
}
