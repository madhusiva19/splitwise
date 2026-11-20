package com.splitwise.service;

import com.splitwise.dto.AuthDtos.ChangePasswordRequest;
import com.splitwise.entity.RefreshToken;
import com.splitwise.entity.User;
import com.splitwise.exception.BadRequestException;
import com.splitwise.exception.TooManyRequestsException;
import com.splitwise.repository.RefreshTokenRepository;
import com.splitwise.repository.UserRepository;
import com.splitwise.security.JwtUtil;
import com.splitwise.security.LoginAttemptService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

// Changing the password while signed in: current password required, other devices signed out.
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class AuthServiceChangePasswordTest {

    @Mock private UserRepository userRepository;
    @Mock private RefreshTokenRepository refreshTokenRepository;
    @Mock private PasswordEncoder passwordEncoder;
    @Mock private JwtUtil jwtUtil;
    @Mock private EmailVerificationService emailVerification;

    private LoginAttemptService loginAttempts;
    private AuthService authService;
    private User user;

    @BeforeEach
    void setUp() {
        loginAttempts = new LoginAttemptService(5, 15, 15);
        authService = new AuthService(userRepository, refreshTokenRepository, passwordEncoder, jwtUtil,
                loginAttempts, emailVerification);
        when(passwordEncoder.encode(anyString())).thenAnswer(i -> "hash:" + i.getArgument(0));
        when(passwordEncoder.matches(anyString(), anyString()))
                .thenAnswer(i -> ("hash:" + i.getArgument(0)).equals(i.getArgument(1)));
        when(userRepository.save(any(User.class))).thenAnswer(i -> i.getArgument(0));
        when(jwtUtil.generateAccessToken(anyString(), anyString())).thenReturn("access");
        when(jwtUtil.generateRefreshToken(anyString(), anyString())).thenReturn("refresh");
        when(refreshTokenRepository.save(any(RefreshToken.class))).thenAnswer(i -> i.getArgument(0));

        user = User.builder().id("u1").name("Asha").email("asha@example.com")
                .passwordHash("hash:old long phrase").emailVerified(true).build();
        when(userRepository.findById("u1")).thenReturn(Optional.of(user));
    }

    private AuthService.ChangedPassword change(String current, String next) {
        return authService.changePassword("u1", new ChangePasswordRequest(current, next));
    }

    @Test
    void setsTheNewPassword_endsOtherSessions_andKeepsThisDeviceSignedIn() {
        AuthService.ChangedPassword result = change("old long phrase", "new long phrase");

        assertThat(user.getPasswordHash()).isEqualTo("hash:new long phrase");
        assertThat(user.getSessionsRevokedAt()).isNotNull();
        // Everything is revoked first, then this device's new token is stored.
        InOrder order = inOrder(refreshTokenRepository);
        order.verify(refreshTokenRepository).revokeAllForUser(eq("u1"), any());
        order.verify(refreshTokenRepository).save(any(RefreshToken.class));
        assertThat(result.session().accessToken()).isEqualTo("access");
        assertThat(result.notice().email()).isEqualTo("asha@example.com");
    }

    @Test
    void aWrongCurrentPasswordIsA400_andChangesNothing() {
        assertThatThrownBy(() -> change("not my password", "new long phrase"))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("current password");
        assertThat(user.getPasswordHash()).isEqualTo("hash:old long phrase");
        verify(refreshTokenRepository, never()).revokeAllForUser(any(), any());
    }

    @Test
    void repeatedWrongCurrentPasswordsLockTheAccount() {
        for (int i = 0; i < 4; i++) {
            final int n = i;
            assertThatThrownBy(() -> change("guess " + n, "new long phrase")).isInstanceOf(BadRequestException.class);
        }
        assertThatThrownBy(() -> change("guess 5", "new long phrase")).isInstanceOf(TooManyRequestsException.class);
        // Locked: even the right password is refused for now.
        assertThatThrownBy(() -> change("old long phrase", "new long phrase"))
                .isInstanceOf(TooManyRequestsException.class);
    }

    @Test
    void theNewPasswordMustFollowThePolicy_andDifferFromTheOldOne() {
        assertThatThrownBy(() -> change("old long phrase", "password123")).isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> change("old long phrase", "old long phrase"))
                .hasMessageContaining("different");
        assertThat(user.getPasswordHash()).isEqualTo("hash:old long phrase");
    }
}
