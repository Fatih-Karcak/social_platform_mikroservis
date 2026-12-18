package com.socialplatform.common.security;

import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.Date;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtVerifierTest {

    private final KeyPair keys = TestKeys.ec();
    private final JwtIssuer issuer = new JwtIssuer(keys.getPrivate(), keys.getPublic(), 900, Clock.systemUTC());
    private final JwtVerifier verifier = new JwtVerifier(TestKeys.publicB64(keys));
    private final UUID userId = UUID.randomUUID();

    @Test
    void acceptsValidTokenAndExposesTimes() {
        var user = verifier.validate(issuer.issue(userId, "ayse")).orElseThrow();
        assertThat(user.id()).isEqualTo(userId);
        assertThat(user.username()).isEqualTo("ayse");
        assertThat(user.getName()).isEqualTo(userId.toString());
        assertThat(user.expiresAt()).isAfter(user.issuedAt());
    }

    @Test
    void rejectsTokenSignedByAnotherKey() {
        KeyPair attacker = TestKeys.ec();
        String forged = new JwtIssuer(attacker.getPrivate(), attacker.getPublic(), 900, Clock.systemUTC())
                .issue(userId, "ayse");
        assertThat(verifier.validate(forged)).isEmpty();
    }

    @Test
    void rejectsKidPointingToKnownKeyButWrongSignature() {
        KeyPair attacker = TestKeys.ec();
        String forged = Jwts.builder().header().keyId(JwtKeys.keyId(keys.getPublic())).and()
                .issuer(JwtVerifier.ISSUER).subject(userId.toString())
                .claim("username", "ayse").claim("type", "access")
                .issuedAt(new Date()).expiration(new Date(System.currentTimeMillis() + 60_000))
                .signWith(attacker.getPrivate(), Jwts.SIG.ES256).compact();
        assertThat(verifier.validate(forged)).isEmpty();
    }

    /** Algoritma karışıklığı: public key'i HMAC sırrı olarak kullanıp HS256 ile imzalama saldırısı. */
    @Test
    void rejectsHs256AlgorithmConfusion() {
        byte[] secret = Base64.getEncoder().encode(keys.getPublic().getEncoded());
        String forged = Jwts.builder().header().keyId(JwtKeys.keyId(keys.getPublic())).and()
                .issuer(JwtVerifier.ISSUER).subject(userId.toString())
                .claim("username", "ayse").claim("type", "access")
                .issuedAt(new Date()).expiration(new Date(System.currentTimeMillis() + 60_000))
                .signWith(Keys.hmacShaKeyFor(secret), Jwts.SIG.HS256).compact();
        assertThat(verifier.validate(forged)).isEmpty();
    }

    @Test
    void rejectsUnsignedToken() {
        String header = b64("{\"alg\":\"none\"}");
        String body = b64("{\"iss\":\"social-platform\",\"sub\":\"" + userId + "\",\"username\":\"a\",\"type\":\"access\"}");
        assertThat(verifier.validate(header + "." + body + ".")).isEmpty();
    }

    @Test
    void rejectsExpiredToken() {
        Clock past = Clock.fixed(Instant.now().minusSeconds(3600), ZoneOffset.UTC);
        String old = new JwtIssuer(keys.getPrivate(), keys.getPublic(), 900, past).issue(userId, "ayse");
        assertThat(verifier.validate(old)).isEmpty();
    }

    @Test
    void rejectsWrongTokenTypeAndIssuer() {
        String refreshLike = Jwts.builder().header().keyId(JwtKeys.keyId(keys.getPublic())).and()
                .issuer(JwtVerifier.ISSUER).subject(userId.toString()).claim("username", "a").claim("type", "refresh")
                .issuedAt(new Date()).expiration(new Date(System.currentTimeMillis() + 60_000))
                .signWith(keys.getPrivate(), Jwts.SIG.ES256).compact();
        String otherIssuer = Jwts.builder().header().keyId(JwtKeys.keyId(keys.getPublic())).and()
                .issuer("evil").subject(userId.toString()).claim("username", "a").claim("type", "access")
                .issuedAt(new Date()).expiration(new Date(System.currentTimeMillis() + 60_000))
                .signWith(keys.getPrivate(), Jwts.SIG.ES256).compact();
        assertThat(verifier.validate(refreshLike)).isEmpty();
        assertThat(verifier.validate(otherIssuer)).isEmpty();
    }

    @Test
    void supportsKeyRotationWithMultiplePublicKeys() {
        KeyPair next = TestKeys.ec();
        var rotating = new JwtVerifier(TestKeys.publicB64(keys) + "," + TestKeys.publicB64(next));
        String oldToken = issuer.issue(userId, "a");
        String newToken = new JwtIssuer(next.getPrivate(), next.getPublic(), 900, Clock.systemUTC()).issue(userId, "a");
        assertThat(rotating.validate(oldToken)).isPresent();
        assertThat(rotating.validate(newToken)).isPresent();
    }

    @Test
    void bearerParsingAndGarbage() {
        assertThat(verifier.validateBearer("Bearer " + issuer.issue(userId, "a"))).isPresent();
        assertThat(verifier.validateBearer("Basic abc")).isEmpty();
        assertThat(verifier.validateBearer(null)).isEmpty();
        assertThat(verifier.validate("x".repeat(5000))).isEmpty();
        assertThat(verifier.validate("not.a.jwt")).isEmpty();
    }

    @Test
    void failsFastWithoutKeysAndMismatchedPair() {
        assertThatThrownBy(() -> new JwtVerifier("")).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> JwtIssuer.requireMatchingPair(keys.getPrivate(), TestKeys.ec().getPublic()))
                .isInstanceOf(IllegalStateException.class);
        JwtIssuer.requireMatchingPair(keys.getPrivate(), keys.getPublic());
    }

    private static String b64(String s) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(s.getBytes(StandardCharsets.UTF_8));
    }
}
