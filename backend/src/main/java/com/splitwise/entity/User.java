package com.splitwise.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;

@Entity
@Table(name = "users")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class User {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private String id;

    @Column(nullable = false, length = 100)
    private String name;

    @Column(nullable = false, unique = true, length = 150)
    private String email;

    @Column(name = "password_hash", nullable = false)
    private String passwordHash;

    // False until the emailed sign-up code is entered. Unverified accounts can't sign in, be
    // found in search or be added to groups.
    @Builder.Default
    @Column(name = "email_verified", nullable = false)
    private boolean emailVerified = false;

    // Set by "log out of all devices" (and later by password changes). Access tokens issued
    // before it are rejected by JwtAuthFilter.
    @Column(name = "sessions_revoked_at")
    private Instant sessionsRevokedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @PrePersist
    public void prePersist() {
        this.createdAt = Instant.now();
    }

    // The request-level cache of logged-in users (see AuthenticatedUserCache) must never outlive
    // a change to the row, e.g. a password reset that revokes sessions.
    @PostUpdate
    @PostRemove
    void forgetCachedPrincipal() {
        com.splitwise.security.AuthenticatedUserCache.evictAfterCommit(id);
    }
}
