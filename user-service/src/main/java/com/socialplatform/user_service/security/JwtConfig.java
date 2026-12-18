package com.socialplatform.user_service.security;

import com.socialplatform.common.security.JwtIssuer;
import com.socialplatform.common.security.JwtKeys;
import com.socialplatform.common.security.RedisTokenRevocationStore;
import com.socialplatform.common.security.TokenRevocationStore;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.security.PrivateKey;
import java.security.PublicKey;
import java.time.Clock;

/** Token İMZALAMA yetkisi yalnızca bu serviste. Diğer servisler sadece public key ile doğrular. */
@Configuration
public class JwtConfig {

    @Bean
    public JwtIssuer jwtIssuer(@Value("${security.jwt.private-key:}") String privateKey,
                               @Value("${security.jwt.public-keys:}") String publicKeys,
                               @Value("${security.jwt.access-ttl-seconds:900}") long ttlSeconds,
                               Clock clock) {
        if (privateKey.isBlank()) {
            throw new IllegalStateException("security.jwt.private-key (JWT_PRIVATE_KEY) tanımlı değil");
        }
        PrivateKey priv = JwtKeys.parsePrivateKey(privateKey);
        // Listedeki İLK public key aktif imzalama anahtarının eşi olmalı (diğerleri rotasyon için eski anahtarlar)
        PublicKey pub = JwtKeys.parsePublicKey(publicKeys.split(",")[0].trim());
        JwtIssuer.requireMatchingPair(priv, pub);
        return new JwtIssuer(priv, pub, ttlSeconds, clock);
    }

    @Bean
    public TokenRevocationStore tokenRevocationStore(StringRedisTemplate redis) {
        return new RedisTokenRevocationStore(redis);
    }
}
