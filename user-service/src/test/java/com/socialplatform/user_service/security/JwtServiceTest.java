package com.socialplatform.user_service.security;

import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtServiceTest {

    private static final String SECRET = "test-secret-test-secret-test-secret-1234";
    private final JwtService jwtService = new JwtService(SECRET, 900);

    @Test
    void roundTripsValidAccessToken() {
        UUID id = UUID.randomUUID();
        String token = jwtService.generateAccessToken(id, "ali");

        assertThat(jwtService.validate(token))
                .contains(new AuthenticatedUser(id, "ali"));
    }

    @Test
    void rejectsShortSecret() {
        assertThatThrownBy(() -> new JwtService("short", 900)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void rejectsTokenSignedWithOtherKey() {
        JwtService other = new JwtService("another-secret-another-secret-another-1", 900);
        String token = other.generateAccessToken(UUID.randomUUID(), "mallory");

        assertThat(jwtService.validate(token)).isEmpty();
    }

    @Test
    void rejectsExpiredToken() {
        JwtService shortLived = new JwtService(SECRET, -120);
        String token = shortLived.generateAccessToken(UUID.randomUUID(), "ali");

        assertThat(jwtService.validate(token)).isEmpty();
    }

    @Test
    void rejectsTokenWithoutAccessType() {
        String token = Jwts.builder()
                .issuer(JwtService.ISSUER)
                .subject(UUID.randomUUID().toString())
                .claim("username", "ali")
                .expiration(new Date(System.currentTimeMillis() + 60_000))
                .signWith(Keys.hmacShaKeyFor(SECRET.getBytes(StandardCharsets.UTF_8)))
                .compact();

        assertThat(jwtService.validate(token)).isEmpty();
    }

    @Test
    void rejectsGarbageAndUnsignedTokens() {
        assertThat(jwtService.validate("not-a-jwt")).isEmpty();
        assertThat(jwtService.validate(null)).isEmpty();
        String unsigned = Jwts.builder().issuer(JwtService.ISSUER).subject(UUID.randomUUID().toString())
                .claim("type", "access").claim("username", "x").compact();
        assertThat(jwtService.validate(unsigned)).isEmpty();
    }
}
