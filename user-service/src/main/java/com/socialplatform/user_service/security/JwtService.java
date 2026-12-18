package com.socialplatform.user_service.security;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.JwtParser;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.Optional;
import java.util.UUID;

/**
 * Access token üretimi ve doğrulaması.
 * <ul>
 *   <li>HS256 imza, en az 256-bit secret zorunlu</li>
 *   <li>issuer + token tipi ("access") doğrulanır, böylece başka amaçla üretilmiş bir token kabul edilmez</li>
 *   <li>Her token'a benzersiz jti verilir (ileride denylist için)</li>
 * </ul>
 */
@Component
public class JwtService {

    public static final String ISSUER = "social-platform";
    private static final String TOKEN_TYPE = "access";
    private static final Logger log = LoggerFactory.getLogger(JwtService.class);

    private final SecretKey signingKey;
    private final JwtParser parser;
    private final long accessTokenTtlSeconds;

    public JwtService(@Value("${security.jwt.secret}") String secret,
                      @Value("${security.jwt.access-ttl-seconds:900}") long accessTokenTtlSeconds) {
        byte[] keyBytes = secret.getBytes(StandardCharsets.UTF_8);
        if (keyBytes.length < 32) {
            throw new IllegalStateException("security.jwt.secret en az 32 byte (256 bit) olmalı");
        }
        if (secret.startsWith("dev-only")) {
            log.warn("Geliştirme JWT secret'ı kullanılıyor — production'da JWT_SECRET ortam değişkenini ayarlayın!");
        }
        this.signingKey = Keys.hmacShaKeyFor(keyBytes);
        this.parser = Jwts.parser()
                .verifyWith(signingKey)
                .requireIssuer(ISSUER)
                .clockSkewSeconds(30)
                .build();
        this.accessTokenTtlSeconds = accessTokenTtlSeconds;
    }

    public String generateAccessToken(UUID userId, String username) {
        Instant now = Instant.now();
        return Jwts.builder()
                .id(UUID.randomUUID().toString())
                .issuer(ISSUER)
                .subject(userId.toString())
                .claim("username", username)
                .claim("type", TOKEN_TYPE)
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plusSeconds(accessTokenTtlSeconds)))
                .signWith(signingKey, Jwts.SIG.HS256)
                .compact();
    }

    public long getAccessTokenTtlSeconds() {
        return accessTokenTtlSeconds;
    }

    /** Token geçerliyse kimliği döner; imza/süre/issuer/tip hatalarında boş döner (asla exception fırlatmaz). */
    public Optional<AuthenticatedUser> validate(String token) {
        if (token == null || token.isBlank()) {
            return Optional.empty();
        }
        try {
            Claims claims = parser.parseSignedClaims(token).getPayload();
            if (!TOKEN_TYPE.equals(claims.get("type", String.class))) {
                return Optional.empty();
            }
            String username = claims.get("username", String.class);
            if (username == null) {
                return Optional.empty();
            }
            return Optional.of(new AuthenticatedUser(UUID.fromString(claims.getSubject()), username));
        } catch (JwtException | IllegalArgumentException e) {
            return Optional.empty();
        }
    }
}
