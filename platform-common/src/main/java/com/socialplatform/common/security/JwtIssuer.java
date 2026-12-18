package com.socialplatform.common.security;

import io.jsonwebtoken.Jwts;

import java.security.PrivateKey;
import java.security.PublicKey;
import java.time.Clock;
import java.time.Instant;
import java.util.Date;
import java.util.UUID;

/**
 * Access token üretici. YALNIZCA user-service'te private key ile oluşturulur.
 * Token'a {@code kid} eklenir; doğrulayıcılar bununla doğru public key'i seçer.
 */
public class JwtIssuer {

    private final PrivateKey privateKey;
    private final String keyId;
    private final long ttlSeconds;
    private final Clock clock;

    public JwtIssuer(PrivateKey privateKey, PublicKey publicKey, long ttlSeconds, Clock clock) {
        if (ttlSeconds < 60 || ttlSeconds > 3600) {
            throw new IllegalStateException("Access token ömrü 60-3600 sn arasında olmalı");
        }
        this.privateKey = privateKey;
        this.keyId = JwtKeys.keyId(publicKey);
        this.ttlSeconds = ttlSeconds;
        this.clock = clock;
    }

    public String issue(UUID userId, String username) {
        Instant now = clock.instant();
        return Jwts.builder()
                .header().keyId(keyId).and()
                .id(UUID.randomUUID().toString())
                .issuer(JwtVerifier.ISSUER)
                .subject(userId.toString())
                .claim(JwtVerifier.CLAIM_USERNAME, username)
                .claim(JwtVerifier.CLAIM_TYPE, JwtVerifier.TOKEN_TYPE)
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plusSeconds(ttlSeconds)))
                .signWith(privateKey, Jwts.SIG.ES256)
                .compact();
    }

    public long ttlSeconds() {
        return ttlSeconds;
    }

    /** Private key'den public key'i türetmek mümkün değil (EC); yapılandırma tutarlılığı için ikisi birlikte verilir. */
    public static void requireMatchingPair(PrivateKey priv, PublicKey pub) {
        try {
            byte[] probe = "probe".getBytes();
            var signer = java.security.Signature.getInstance("SHA256withECDSA");
            signer.initSign(priv);
            signer.update(probe);
            byte[] sig = signer.sign();
            var verifier = java.security.Signature.getInstance("SHA256withECDSA");
            verifier.initVerify(pub);
            verifier.update(probe);
            if (!verifier.verify(sig)) {
                throw new IllegalStateException("JWT private ve public key eşleşmiyor");
            }
        } catch (java.security.GeneralSecurityException e) {
            throw new IllegalStateException("JWT anahtar çifti doğrulanamadı", e);
        }
    }
}
