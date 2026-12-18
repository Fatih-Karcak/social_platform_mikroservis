package com.socialplatform.feed_service.dto;

import com.socialplatform.feed_service.exception.BadRequestException;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;

/**
 * Keyset sayfalama imleci: (createdAt, id). OFFSET'in aksine büyük tablolarda da sabit maliyetlidir
 * ve sayfalar arasında yeni gönderi eklense bile tekrar/atlama olmaz.
 */
public record Cursor(Instant createdAt, UUID id) {

    /** İlk sayfa: her şeyden "büyük" bir başlangıç noktası. */
    public static final Cursor START = new Cursor(Instant.parse("9999-12-31T23:59:59Z"),
            UUID.fromString("ffffffff-ffff-ffff-ffff-ffffffffffff"));

    public static Cursor decode(String raw) {
        if (raw == null || raw.isBlank()) {
            return START;
        }
        try {
            String decoded = new String(Base64.getUrlDecoder().decode(raw), StandardCharsets.UTF_8);
            String[] parts = decoded.split("\\|", 2);
            String[] time = parts[0].split("\\.", 2);
            return new Cursor(Instant.ofEpochSecond(Long.parseLong(time[0]), Long.parseLong(time[1])),
                    UUID.fromString(parts[1]));
        } catch (RuntimeException e) {
            throw new BadRequestException("Geçersiz cursor");
        }
    }

    public String encode() {
        String raw = createdAt.getEpochSecond() + "." + createdAt.getNano() + "|" + id;
        return Base64.getUrlEncoder().withoutPadding().encodeToString(raw.getBytes(StandardCharsets.UTF_8));
    }
}
