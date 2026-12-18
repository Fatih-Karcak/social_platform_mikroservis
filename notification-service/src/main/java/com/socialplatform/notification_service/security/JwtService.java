package com.socialplatform.notification_service.security;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.JwtParser;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.UUID;

/** Yalnızca doğrulama yapar; token'ı user-service üretir. Kurallar user-service ile birebir aynıdır. */
@Component
public class JwtService {

    public static final String ISSUER = "social-platform";
    private final JwtParser parser;

    public JwtService(@Value("${security.jwt.secret}") String secret) {
        byte[] keyBytes = secret.getBytes(StandardCharsets.UTF_8);
        if (keyBytes.length < 32) {
            throw new IllegalStateException("security.jwt.secret en az 32 byte (256 bit) olmalı");
        }
        this.parser = Jwts.parser()
                .verifyWith(Keys.hmacShaKeyFor(keyBytes))
                .requireIssuer(ISSUER)
                .clockSkewSeconds(30)
                .build();
    }

    public Optional<AuthenticatedUser> validate(String token) {
        if (token == null || token.isBlank()) {
            return Optional.empty();
        }
        try {
            Claims claims = parser.parseSignedClaims(token).getPayload();
            String username = claims.get("username", String.class);
            if (!"access".equals(claims.get("type", String.class)) || username == null) {
                return Optional.empty();
            }
            return Optional.of(new AuthenticatedUser(UUID.fromString(claims.getSubject()), username));
        } catch (JwtException | IllegalArgumentException e) {
            return Optional.empty();
        }
    }
}
