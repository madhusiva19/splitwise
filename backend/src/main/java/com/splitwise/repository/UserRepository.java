package com.splitwise.repository;

import com.splitwise.entity.User;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface UserRepository extends JpaRepository<User, String> {
    Optional<User> findByEmail(String email);
    boolean existsByEmail(String email);
    boolean existsByEmailIgnoreCase(String email);
    List<User> findAllByEmailIgnoreCase(String email);

    /**
     * Looks a user up by email without caring about case. New accounts are stored lowercased,
     * but older rows may not be, so an exact match wins; otherwise a single case-insensitive
     * match is used (two old accounts differing only in case are left ambiguous: no match).
     */
    default Optional<User> findByEmailNormalized(String email) {
        if (email == null) return Optional.empty();
        String trimmed = email.trim();
        Optional<User> exact = findByEmail(trimmed);
        if (exact.isPresent()) return exact;
        List<User> matches = findAllByEmailIgnoreCase(trimmed);
        return matches.size() == 1 ? Optional.of(matches.get(0)) : Optional.empty();
    }

    List<User> findTop10ByNameContainingIgnoreCaseOrEmailContainingIgnoreCaseOrderByNameAsc(String name, String email);

    // Unverified accounts can't sign in or be added to groups, so they own nothing; the
    // membership check is a safety net. Their codes go with them (ON DELETE CASCADE).
    @org.springframework.data.jpa.repository.Modifying
    @org.springframework.data.jpa.repository.Query("""
            delete from User u where u.emailVerified = false and u.createdAt < :cutoff
            and not exists (select m.id from GroupMember m where m.user = u)""")
    int deleteUnverifiedCreatedBefore(@org.springframework.data.repository.query.Param("cutoff") java.time.Instant cutoff);
}
