package com.splitwise.service;

import com.splitwise.entity.User;
import com.splitwise.repository.RefreshTokenRepository;
import com.splitwise.repository.UserRepository;
import com.splitwise.security.JwtUtil;
import com.splitwise.security.LoginAttemptService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AuthServiceLogoutEverywhereTest {

    @Mock private UserRepository userRepository;
    @Mock private RefreshTokenRepository refreshTokenRepository;
    @Mock private PasswordEncoder passwordEncoder;
    @Mock private JwtUtil jwtUtil;
    @Mock private EmailVerificationService emailVerification;

    @Test
    void stampsTheUserAndRevokesEveryRefreshToken() {
        AuthService authService = new AuthService(userRepository, refreshTokenRepository, passwordEncoder, jwtUtil,
                new LoginAttemptService(5, 15, 15), emailVerification);
        User user = User.builder().id("u1").name("Asha").email("asha@example.com").passwordHash("h").build();
        when(userRepository.findById("u1")).thenReturn(Optional.of(user));
        Instant before = Instant.now();

        authService.logoutEverywhere("u1");

        assertThat(user.getSessionsRevokedAt()).isBetween(before, Instant.now());
        verify(userRepository).save(user);
        verify(refreshTokenRepository).revokeAllForUser(eq("u1"), any(Instant.class));
    }
}
