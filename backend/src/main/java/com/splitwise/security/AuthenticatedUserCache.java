package com.splitwise.security;

import com.splitwise.entity.User;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Remembers who a request's cookie belongs to for a few seconds, so the page's many calls don't
 * each pay a database round trip (about 200 ms to a remote Neon database) just to rebuild the
 * logged-in user before any real work starts.
 *
 * <p>Safety: whenever a user row changes (password reset or change, "log out of all devices",
 * verification) {@link com.splitwise.entity.User} evicts its entry once that transaction has
 * committed, so a revoked session stops working at once. Only a change made by another
 * backend instance, or directly in the database, can take up to {@link #TTL} to be noticed.
 * Static because the evicting side is a JPA entity callback, which Spring can't inject into.
 */
public final class AuthenticatedUserCache {

    static final Duration TTL = Duration.ofSeconds(15);
    private static final int MAX_ENTRIES = 5_000;

    private record Entry(User user, long expiresAtNanos) {}

    private static final Map<String, Entry> CACHE = new ConcurrentHashMap<>();

    private AuthenticatedUserCache() {}

    public static Optional<User> get(String userId) {
        Entry e = CACHE.get(userId);
        if (e == null) return Optional.empty();
        if (System.nanoTime() - e.expiresAtNanos() >= 0) {
            CACHE.remove(userId, e);
            return Optional.empty();
        }
        return Optional.of(e.user());
    }

    public static void put(User user) {
        if (CACHE.size() >= MAX_ENTRIES) {
            long now = System.nanoTime();
            CACHE.values().removeIf(e -> now - e.expiresAtNanos() >= 0);
            if (CACHE.size() >= MAX_ENTRIES) CACHE.clear();
        }
        CACHE.put(user.getId(), new Entry(user, System.nanoTime() + TTL.toNanos()));
    }

    public static void evict(String userId) {
        if (userId != null) CACHE.remove(userId);
    }

    /** Evicts once the surrounding transaction commits (so a concurrent request can't re-cache the old row). */
    public static void evictAfterCommit(String userId) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCompletion(int status) {
                    evict(userId);
                }
            });
        } else {
            evict(userId);
        }
    }

    /** For tests. */
    public static void clear() {
        CACHE.clear();
    }
}
