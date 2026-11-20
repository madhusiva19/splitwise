package com.splitwise.security;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Per-account login throttling, on top of the per-IP limit in {@link RateLimitFilter}. The IP
 * limit stops one machine hammering the login form; this stops many machines (a botnet)
 * guessing one person's password.
 *
 * <p>After {@code maxFailures} wrong passwords within {@code window}, the email is locked for
 * {@code lockDuration}; even the right password is refused until then. A successful login
 * clears the count.
 *
 * <p>It is keyed by the email that was typed, whether or not an account exists, so a lockout
 * message never reveals which emails are registered. The lock is short on purpose: anyone can
 * type someone else's email, so a long lock would let an attacker keep a real user out.
 *
 * <p>In memory, like the IP limiter: fine for the single API instance this app runs; a restart
 * clears it.
 */
@Component
public class LoginAttemptService {

    private final int maxFailures;
    private final Duration window;
    private final Duration lockDuration;
    private final Clock clock;

    private final ConcurrentHashMap<String, Attempts> byEmail = new ConcurrentHashMap<>();

    private static final class Attempts {
        int failures;
        Instant firstFailureAt;
        Instant lockedUntil;
    }

    @Autowired
    public LoginAttemptService(@Value("${app.auth.lockout.max-failures:5}") int maxFailures,
                               @Value("${app.auth.lockout.window-minutes:15}") long windowMinutes,
                               @Value("${app.auth.lockout.lock-minutes:15}") long lockMinutes) {
        this(maxFailures, Duration.ofMinutes(windowMinutes), Duration.ofMinutes(lockMinutes), Clock.systemUTC());
    }

    LoginAttemptService(int maxFailures, Duration window, Duration lockDuration, Clock clock) {
        this.maxFailures = maxFailures;
        this.window = window;
        this.lockDuration = lockDuration;
        this.clock = clock;
    }

    /** How long the email is still locked for, if it is. */
    public Optional<Duration> lockedFor(String email) {
        Attempts a = byEmail.get(key(email));
        if (a == null) return Optional.empty();
        synchronized (a) {
            Instant now = clock.instant();
            if (a.lockedUntil != null && now.isBefore(a.lockedUntil)) {
                return Optional.of(Duration.between(now, a.lockedUntil));
            }
            return Optional.empty();
        }
    }

    /** Records a wrong password. Returns the lock duration if this failure triggered a lock. */
    public Optional<Duration> recordFailure(String email) {
        Instant now = clock.instant();
        Attempts a = byEmail.computeIfAbsent(key(email), k -> new Attempts());
        synchronized (a) {
            boolean windowExpired = a.firstFailureAt == null || now.isAfter(a.firstFailureAt.plus(window));
            boolean lockExpired = a.lockedUntil != null && !now.isBefore(a.lockedUntil);
            if (windowExpired || lockExpired) {
                a.failures = 0;
                a.firstFailureAt = now;
                a.lockedUntil = null;
            }
            a.failures++;
            if (a.failures >= maxFailures) {
                a.lockedUntil = now.plus(lockDuration);
                return Optional.of(lockDuration);
            }
        }
        cleanup(now);
        return Optional.empty();
    }

    public void recordSuccess(String email) {
        byEmail.remove(key(email));
    }

    private void cleanup(Instant now) {
        if (byEmail.size() < 10_000) return;
        Duration keep = window.compareTo(lockDuration) > 0 ? window : lockDuration;
        byEmail.entrySet().removeIf(e -> {
            Attempts a = e.getValue();
            synchronized (a) {
                Instant last = a.lockedUntil != null ? a.lockedUntil : a.firstFailureAt;
                return last == null || now.isAfter(last.plus(keep));
            }
        });
    }

    private static String key(String email) {
        return email == null ? "" : email.trim().toLowerCase(Locale.ROOT);
    }

    /** "15 minutes", "1 minute": rounded up, never "0 minutes". */
    public static String describe(Duration d) {
        long minutes = Math.max(1, (d.toSeconds() + 59) / 60);
        return minutes + (minutes == 1 ? " minute" : " minutes");
    }
}
