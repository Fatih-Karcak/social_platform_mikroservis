package com.socialplatform.common;

import com.socialplatform.common.kafka.OutboxKafkaProducer;
import com.socialplatform.common.outbox.OutboxRelay;
import com.socialplatform.common.outbox.OutboxWriter;
import com.socialplatform.common.security.JwtAuthenticationFilter;
import com.socialplatform.common.security.JwtVerifier;
import com.socialplatform.common.security.TokenRevocationStore;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Duration;
import java.util.Optional;

/** Tüm servislerin paylaştığı altyapı bileşenleri. */
@AutoConfiguration
public class PlatformAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    public Clock clock() {
        return Clock.systemUTC();
    }

    @Bean
    @ConditionalOnMissingBean
    public JwtVerifier jwtVerifier(@Value("${security.jwt.public-keys:}") String publicKeys) {
        return new JwtVerifier(publicKeys);
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
    @ConditionalOnClass(name = "org.springframework.security.web.SecurityFilterChain")
    static class ServletSecurity {

        @Bean
        public JwtAuthenticationFilter jwtAuthenticationFilter(JwtVerifier verifier,
                                                               ObjectProvider<TokenRevocationStore> revocations) {
            return new JwtAuthenticationFilter(verifier, Optional.ofNullable(revocations.getIfAvailable()));
        }

        /** Filtre yalnızca Spring Security zincirinde çalışsın; servlet konteynerine ayrıca kaydedilmesin. */
        @Bean
        public FilterRegistrationBean<JwtAuthenticationFilter> jwtFilterRegistration(JwtAuthenticationFilter filter) {
            var registration = new FilterRegistrationBean<>(filter);
            registration.setEnabled(false);
            return registration;
        }
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(name = {"org.springframework.jdbc.core.JdbcTemplate",
            "org.springframework.kafka.core.KafkaTemplate"})
    @ConditionalOnProperty(name = "outbox.enabled", havingValue = "true")
    @EnableScheduling
    static class Outbox {

        @Bean
        public OutboxWriter outboxWriter(JdbcTemplate jdbc, JsonMapper json) {
            return new OutboxWriter(jdbc, json);
        }

        @Bean
        public OutboxRelay outboxRelay(JdbcTemplate jdbc, PlatformTransactionManager txManager,
                                       @Value("${spring.kafka.bootstrap-servers}") String bootstrapServers,
                                       @Value("${outbox.relay.batch-size:200}") int batchSize,
                                       @Value("${outbox.retention:P7D}") Duration retention) {
            return new OutboxRelay(jdbc, new TransactionTemplate(txManager),
                    OutboxKafkaProducer.create(bootstrapServers), batchSize, retention);
        }
    }
}
