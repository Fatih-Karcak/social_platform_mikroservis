package com.socialplatform.common.security;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.JwtParser;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.LocatorAdapter;
import io.jsonwebtoken.ProtectedHeader;

import java.security.Key;
import java.security.PublicKey;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Access token doğrulayıcı. Servisler yalnızca PUBLIC key bilir: herhangi bir servis (ör. güvenilmeyen
 * görselleri işleyen media-service) ele geçirilse bile token ÜRETİLEMEZ — HS256 paylaşılan sırrın aksine.
 * <ul>
 *   <li>Yalnızca ES256 kabul edilir; "alg" değiştirme (none/HS256 ile public key) saldırıları jjwt tarafından reddedilir</li>
 *   <li>{@code kid} başlığına göre anahtar seçilir: birden fazla public key verilerek kesintisiz rotasyon yapılır</li>
 *   <li>issuer, token tipi ve zorunlu claim'ler doğrulanır; hata durumunda istisna değil boş sonuç döner</li>
 * </ul>
 */
public class JwtVerifier {

    public static final String ISSUER = "social-platform";
    public static final String TOKEN_TYPE = "access";
    public static final String CLAIM_TYPE = "type";
    public static final String CLAIM_USERNAME = "username";

    private final Map<String, PublicKey> keysById;
    private final JwtParser parser;

    public JwtVerifier(String publicKeysCsv) {
        if (publicKeysCsv == null || publicKeysCsv.isBlank()) {
            throw new IllegalStateException(
                    "security.jwt.public-keys tanımlı değil (JWT_PUBLIC_KEYS). scripts/generate-env.sh ile üretin.");
        }
        Map<String, PublicKey> keys = new LinkedHashMap<>();
        Arrays.stream(publicKeysCsv.split(","))
                .map(String::trim).filter(s -> !s.isEmpty())
                .map(JwtKeys::parsePublicKey)
                .forEach(k -> keys.put(JwtKeys.keyId(k), k));
        this.keysById = Map.copyOf(keys);
        this.parser = Jwts.parser()
                .keyLocator(new LocatorAdapter<Key>() {
                    @Override
                    protected Key locate(ProtectedHeader header) {
                        if (!"ES256".equals(header.getAlgorithm())) {
                            throw new JwtException("Desteklenmeyen algoritma");
                        }
                        PublicKey key = header.getKeyId() == null ? null : keysById.get(header.getKeyId());
                        if (key == null) {
                            throw new JwtException("Bilinmeyen anahtar kimliği");
                        }
                        return key;
                    }
                })
                .requireIssuer(ISSUER)
                .clockSkewSeconds(30)
                .build();
    }

    public Optional<AuthenticatedUser> validate(String token) {
        if (token == null || token.isBlank() || token.length() > 4096) {
            return Optional.empty();
        }
        try {
            Claims claims = parser.parseSignedClaims(token).getPayload();
            String username = claims.get(CLAIM_USERNAME, String.class);
            if (!TOKEN_TYPE.equals(claims.get(CLAIM_TYPE, String.class)) || username == null
                    || claims.getIssuedAt() == null || claims.getExpiration() == null) {
                return Optional.empty();
            }
            return Optional.of(new AuthenticatedUser(UUID.fromString(claims.getSubject()), username,
                    claims.getIssuedAt().toInstant(), claims.getExpiration().toInstant()));
        } catch (JwtException | IllegalArgumentException | ClassCastException e) {
            return Optional.empty();
        }
    }

    /** Bearer başlığından token'ı ayıklar. */
    public Optional<AuthenticatedUser> validateBearer(String authorizationHeader) {
        if (authorizationHeader == null || !authorizationHeader.regionMatches(true, 0, "Bearer ", 0, 7)) {
            return Optional.empty();
        }
        return validate(authorizationHeader.substring(7).trim());
    }
}
