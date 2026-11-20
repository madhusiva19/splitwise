package com.splitwise.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;

/**
 * Stores a hash of each issued refresh token so logout / revocation is possible
 * server-side (a stateless JWT alone can't be "deleted" once issued).
 */
@Entity
@Table(name = "refresh_tokens")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class RefreshToken {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private String id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @Column(name = "token_hash", nullable = false, unique = true)
    private String tokenHash;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    // Every token rotated from the same login shares this id, so replaying an already-rotated
    // token can revoke the whole chain (the attacker's copy and the victim's newer one).
    @Column(name = "family_id", nullable = false)
    private String familyId;

    @Column(nullable = false)
    @Builder.Default
    private boolean revoked = false;

    @Column(name = "revoked_at")
    private Instant revokedAt;

    public void revoke(Instant when) {
        this.revoked = true;
        this.revokedAt = when;
    }

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @PrePersist
    public void prePersist() {
        this.createdAt = Instant.now();
    }
}
