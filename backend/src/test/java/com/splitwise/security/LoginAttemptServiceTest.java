package com.splitwise.security;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;

class LoginAttemptServiceTest {

    private MutableClock clock;
    private LoginAttemptService attempts;

    /** A clock the test can move forward. */
    static final class MutableClock extends Clock {
        Instant now = Instant.parse("2026-11-11T10:00:00Z");
        @Override public ZoneOffset getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(java.time.ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
        void advance(Duration d) { now = now.plus(d); }
    }

    @BeforeEach
    void setUp() {
        clock = new MutableClock();
        attempts = new LoginAttemptService(5, Duration.ofMinutes(15), Duration.ofMinutes(15), clock);
    }

    @Test
    void locksOnTheFifthFailure() {
        for (int i = 0; i < 4; i++) {
            assertThat(attempts.recordFailure("a@example.com")).isEmpty();
        }
        assertThat(attempts.lockedFor("a@example.com")).isEmpty();
        assertThat(attempts.recordFailure("a@example.com")).contains(Duration.ofMinutes(15));
        assertThat(attempts.lockedFor("a@example.com")).isPresent();
    }

    @Test
    void lockExpires() {
        for (int i = 0; i < 5; i++) attempts.recordFailure("a@example.com");
        clock.advance(Duration.ofMinutes(15).plusSeconds(1));
        assertThat(attempts.lockedFor("a@example.com")).isEmpty();
        // ...and the count starts over.
        assertThat(attempts.recordFailure("a@example.com")).isEmpty();
    }

    @Test
    void failuresSpreadBeyondTheWindowDontAddUp() {
        for (int i = 0; i < 4; i++) attempts.recordFailure("a@example.com");
        clock.advance(Duration.ofMinutes(16));
        assertThat(attempts.recordFailure("a@example.com")).isEmpty();
        assertThat(attempts.lockedFor("a@example.com")).isEmpty();
    }

    @Test
    void successClearsTheCount() {
        for (int i = 0; i < 4; i++) attempts.recordFailure("a@example.com");
        attempts.recordSuccess("a@example.com");
        assertThat(attempts.recordFailure("a@example.com")).isEmpty();
    }

    @Test
    void emailsAreCaseAndSpaceInsensitive() {
        for (int i = 0; i < 5; i++) attempts.recordFailure(" A@Example.COM ");
        assertThat(attempts.lockedFor("a@example.com")).isPresent();
    }

    @Test
    void accountsAreIndependent() {
        for (int i = 0; i < 5; i++) attempts.recordFailure("a@example.com");
        assertThat(attempts.lockedFor("b@example.com")).isEmpty();
    }

    @Test
    void describeRoundsUp() {
        assertThat(LoginAttemptService.describe(Duration.ofSeconds(5))).isEqualTo("1 minute");
        assertThat(LoginAttemptService.describe(Duration.ofSeconds(61))).isEqualTo("2 minutes");
        assertThat(LoginAttemptService.describe(Duration.ofMinutes(15))).isEqualTo("15 minutes");
    }
}
