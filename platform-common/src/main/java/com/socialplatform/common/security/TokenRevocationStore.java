package com.socialplatform.common.security;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

/**
 * Kullanıcı bazlı access token iptali ("şu andan önce verilen tüm token'lar geçersiz").
 * <p>Stateless JWT'lerin zayıf noktası: "tüm cihazlardan çık" veya refresh token hırsızlığı tespit edildiğinde
 * hâlihazırda verilmiş access token'lar süresi dolana kadar (15 dk) geçerli kalırdı. Bu kayıt, ilgili kullanıcının
 * o andan önce verilmiş token'larını gateway ve WebSocket katmanlarında anında geçersiz kılar.
 * Kayıt, en uzun access token ömrü kadar tutulur; sonrasında zaten tüm eski token'ların süresi dolmuştur.
 */
public interface TokenRevocationStore {

    String KEY_PREFIX = "auth:revoked-before:";

    static String key(UUID userId) {
        return KEY_PREFIX + userId;
    }

    void revokeAllIssuedBefore(UUID userId, Instant instant, Duration retention);

    boolean isRevoked(AuthenticatedUser user);

    /** iat saniye hassasiyetindedir: aynı saniyede verilen token'ları da kapsamak için yukarı yuvarlanır. */
    static long cutoffEpochSecond(Instant instant) {
        return instant.getNano() == 0 ? instant.getEpochSecond() : instant.getEpochSecond() + 1;
    }
}
