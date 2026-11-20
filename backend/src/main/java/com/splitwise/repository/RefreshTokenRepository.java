package com.splitwise.repository;

import com.splitwise.entity.RefreshToken;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Optional;

public interface RefreshTokenRepository extends JpaRepository<RefreshToken, String> {
    Optional<RefreshToken> findByTokenHash(String tokenHash);

    // Row lock for refresh, so two concurrent requests with the same token can't both rotate it.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from RefreshToken r where r.tokenHash = :tokenHash")
    Optional<RefreshToken> findByTokenHashForUpdate(@Param("tokenHash") String tokenHash);

    @Modifying
    @Query("update RefreshToken r set r.revoked = true, r.revokedAt = :now where r.familyId = :familyId and r.revoked = false")
    int revokeFamily(@Param("familyId") String familyId, @Param("now") Instant now);

    @Modifying
    @Query("update RefreshToken r set r.revoked = true, r.revokedAt = :now where r.user.id = :userId and r.revoked = false")
    int revokeAllForUser(@Param("userId") String userId, @Param("now") Instant now);

    // Only expired rows are deleted. Revoked-but-unexpired rows are kept until they expire, so a
    // replayed rotated token is still recognised as reuse instead of just "unknown".
    @Modifying
    @Query("delete from RefreshToken r where r.expiresAt < :now")
    int deleteExpiredTokens(@Param("now") Instant now);
}
