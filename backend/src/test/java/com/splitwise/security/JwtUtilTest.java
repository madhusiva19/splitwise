package com.splitwise.security;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;

class JwtUtilTest {

    private JwtUtil jwtUtil;

    @BeforeEach
    void setUp() {
        jwtUtil = new JwtUtil();
        ReflectionTestUtils.setField(jwtUtil, "secret", "test-secret-that-is-long-enough-for-hs256-0123456789");
        ReflectionTestUtils.setField(jwtUtil, "accessTokenExpirationMs", 900_000L);
        ReflectionTestUtils.setField(jwtUtil, "refreshTokenExpirationMs", 604_800_000L);
    }

    @Test
    void tokensIssuedInTheSameSecondAreStillUnique() {
        // Regression: a login immediately followed by a refresh used to produce byte-identical
        // refresh tokens, which collided on the unique token_hash column (HTTP 500).
        String first = jwtUtil.generateRefreshToken("u1", "a@example.com");
        String second = jwtUtil.generateRefreshToken("u1", "a@example.com");
        assertThat(first).isNotEqualTo(second);
    }

    @Test
    void shortSecretFailsAtStartup() {
        ReflectionTestUtils.setField(jwtUtil, "secret", "too-short");
        org.assertj.core.api.Assertions.assertThatThrownBy(jwtUtil::validateSecret)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("JWT_SECRET");
    }

    @Test
    void longEnoughSecretPasses() {
        jwtUtil.validateSecret();
    }

    @Test
    void tokenRoundTrips() {
        String token = jwtUtil.generateRefreshToken("u1", "a@example.com");
        assertThat(jwtUtil.isTokenValid(token)).isTrue();
        assertThat(jwtUtil.extractUserId(token)).isEqualTo("u1");
        assertThat(jwtUtil.extractTokenType(token)).isEqualTo("REFRESH");
    }
}
