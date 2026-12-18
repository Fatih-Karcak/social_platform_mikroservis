package com.socialplatform.user_service.entity;

import jakarta.persistence.*;

import java.time.Instant;
import java.util.UUID;

/**
 * Refresh token'ın kendisi değil, yalnızca SHA-256 hash'i saklanır (DB sızıntısında token'lar kullanılamaz).
 * Aynı login oturumundan türeyen tüm token'lar aynı {@code familyId}'yi paylaşır.
 */
@Entity
@Table(name = "refresh_tokens")
public class RefreshToken {

    @Id
    @GeneratedValue
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @Column(name = "token_hash", nullable = false, unique = true)
    private String tokenHash;

    @Column(name = "family_id", nullable = false)
    private UUID familyId;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(nullable = false)
    private boolean revoked = false;

    @Column(name = "revoked_at")
    private Instant revokedAt;

    @Column(nullable = false)
    private boolean rotated = false;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    protected RefreshToken() {}

    public RefreshToken(User user, String tokenHash, UUID familyId, Instant expiresAt) {
        this.user = user;
        this.tokenHash = tokenHash;
        this.familyId = familyId;
        this.expiresAt = expiresAt;
    }

    public boolean isExpired() {
        return !expiresAt.isAfter(Instant.now());
    }

    public void revoke() {
        if (!revoked) {
            this.revoked = true;
            this.revokedAt = Instant.now();
        }
    }

    /** Rotation: token yenisiyle değiştirildi (logout'tan ayırt etmek için). */
    public void rotate() {
        revoke();
        this.rotated = true;
    }

    public boolean wasRotatedWithin(java.time.Duration window) {
        return rotated && revokedAt != null && revokedAt.isAfter(Instant.now().minus(window));
    }

    public UUID getId() { return id; }
    public User getUser() { return user; }
    public String getTokenHash() { return tokenHash; }
    public UUID getFamilyId() { return familyId; }
    public Instant getExpiresAt() { return expiresAt; }
    public boolean isRevoked() { return revoked; }
}
