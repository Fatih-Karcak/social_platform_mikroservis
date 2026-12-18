package com.socialplatform.common.security;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;

/**
 * ES256 (ECDSA P-256) anahtar yardımcıları.
 * <p>Anahtarlar tek satırlık Base64 DER olarak verilir (ortam değişkeni/secret dosyasıyla taşımak kolay):
 * public = X.509 SubjectPublicKeyInfo, private = PKCS#8. PEM başlıkları ve boşluklar da kabul edilir.
 */
public final class JwtKeys {

    public static final String ALGORITHM = "EC";

    private JwtKeys() {}

    public static PublicKey parsePublicKey(String encoded) {
        try {
            return KeyFactory.getInstance(ALGORITHM).generatePublic(new X509EncodedKeySpec(decode(encoded)));
        } catch (GeneralSecurityException | IllegalArgumentException e) {
            throw new IllegalStateException("Geçersiz JWT public key (Base64 DER, EC P-256 bekleniyor)", e);
        }
    }

    public static PrivateKey parsePrivateKey(String encoded) {
        try {
            return KeyFactory.getInstance(ALGORITHM).generatePrivate(new PKCS8EncodedKeySpec(decode(encoded)));
        } catch (GeneralSecurityException | IllegalArgumentException e) {
            throw new IllegalStateException("Geçersiz JWT private key (Base64 PKCS#8, EC P-256 bekleniyor)", e);
        }
    }

    /** Anahtar kimliği: public key'in SHA-256 özetinin ilk 12 baytı (base64url). Anahtar rotasyonunu sağlar. */
    public static String keyId(PublicKey key) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(key.getEncoded());
            byte[] head = new byte[12];
            System.arraycopy(digest, 0, head, 0, head.length);
            return Base64.getUrlEncoder().withoutPadding().encodeToString(head);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    private static byte[] decode(String encoded) {
        if (encoded == null || encoded.isBlank()) {
            throw new IllegalArgumentException("boş anahtar");
        }
        String body = encoded.replaceAll("-----(BEGIN|END) [A-Z ]+-----", "").replaceAll("\\s", "");
        return Base64.getDecoder().decode(body.getBytes(StandardCharsets.US_ASCII));
    }
}
