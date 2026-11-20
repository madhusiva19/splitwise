package com.splitwise.service;

import com.splitwise.dto.AuthDtos.LoginRequest;
import com.splitwise.dto.AuthDtos.ResetPasswordRequest;
import com.splitwise.entity.User;
import com.splitwise.entity.VerificationPurpose;
import com.splitwise.exception.BadRequestException;
import com.splitwise.exception.TooManyRequestsException;
import com.splitwise.exception.UnauthorizedException;
import com.splitwise.repository.RefreshTokenRepository;
import com.splitwise.repository.UserRepository;
import com.splitwise.security.JwtUtil;
import com.splitwise.security.LoginAttemptService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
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
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

// Forgot password: an emailed code sets a new password and ends every session.
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class AuthServicePasswordResetTest {

    @Mock private UserRepository userRepository;
    @Mock private RefreshTokenRepository refreshTokenRepository;
    @Mock private PasswordEncoder passwordEncoder;
    @Mock private JwtUtil jwtUtil;
    @Mock private EmailVerificationService emailVerification;

    private LoginAttemptService loginAttempts;
    private AuthService authService;

    @BeforeEach
    void setUp() {
        loginAttempts = new LoginAttemptService(5, 15, 15);
        authService = new AuthService(userRepository, refreshTokenRepository, passwordEncoder, jwtUtil,
                loginAttempts, emailVerification);
        when(passwordEncoder.encode(anyString())).thenAnswer(i -> "hash:" + i.getArgument(0));
        when(passwordEncoder.matches(anyString(), anyString()))
                .thenAnswer(i -> ("hash:" + i.getArgument(0)).equals(i.getArgument(1)));
        when(userRepository.save(any(User.class))).thenAnswer(i -> i.getArgument(0));
        when(emailVerification.issueCode(any(User.class), eq(VerificationPurpose.PASSWORD_RESET))).thenReturn("654321");
    }

    private User existing(boolean verified) {
        User u = User.builder().id("u1").name("Asha").email("asha@example.com")
                .passwordHash("hash:old password here").emailVerified(verified).build();
        when(userRepository.findByEmailNormalized("asha@example.com")).thenReturn(Optional.of(u));
        return u;
    }

    private static ResetPasswordRequest reset(String code, String newPassword) {
        return new ResetPasswordRequest("Asha@Example.com", code, newPassword);
    }

    @Test
    void requestingAResetIssuesAResetCode() {
        existing(true);

        Optional<AuthService.PendingVerification> pending = authService.requestPasswordReset(" Asha@Example.com ");

        assertThat(pending).isPresent();
        assertThat(pending.get().code()).isEqualTo("654321");
        assertThat(pending.get().email()).isEqualTo("asha@example.com");
    }

    @Test
    void noResetCodeForUnknownOrUnverifiedEmails() {
        assertThat(authService.requestPasswordReset("nobody@example.com")).isEmpty();
        existing(false);
        assertThat(authService.requestPasswordReset("asha@example.com")).isEmpty();
        verify(emailVerification, never()).issueCode(any(), any());
    }

    @Test
    void theRightCodeSetsTheNewPassword_andEndsEverySession() {
        User u = existing(true);

        AuthService.PasswordChanged changed = authService.resetPassword(reset("654321", "a brand new phrase"));

        verify(emailVerification).checkCode(u, VerificationPurpose.PASSWORD_RESET, "654321");
        assertThat(u.getPasswordHash()).isEqualTo("hash:a brand new phrase");
        assertThat(u.getSessionsRevokedAt()).isNotNull();
        verify(refreshTokenRepository).revokeAllForUser(eq("u1"), any());
        assertThat(changed.email()).isEqualTo("asha@example.com");
    }

    @Test
    void aWrongCodeChangesNothing() {
        User u = existing(true);
        doThrow(new BadRequestException("That code isn't right. 4 tries left."))
                .when(emailVerification).checkCode(eq(u), eq(VerificationPurpose.PASSWORD_RESET), eq("000000"));

        assertThatThrownBy(() -> authService.resetPassword(reset("000000", "a brand new phrase")))
                .hasMessageContaining("4 tries left");
        assertThat(u.getPasswordHash()).isEqualTo("hash:old password here");
        verify(refreshTokenRepository, never()).revokeAllForUser(any(), any());
    }

    @Test
    void aWeakNewPasswordIsRefusedBeforeTheCodeIsUsedUp() {
        User u = existing(true);

        assertThatThrownBy(() -> authService.resetPassword(reset("654321", "password123")))
                .isInstanceOf(BadRequestException.class);
        verify(emailVerification, never()).checkCode(any(), any(), any());
        assertThat(u.getPasswordHash()).isEqualTo("hash:old password here");
    }

    @Test
    void unknownEmailGetsTheSameAnswerAsNoCode() {
        assertThatThrownBy(() -> authService.resetPassword(
                new ResetPasswordRequest("nobody@example.com", "654321", "a brand new phrase")))
                .hasMessageContaining("No code is waiting");
    }

    @Test
    void aResetLiftsTheSignInLock() {
        existing(true);
        for (int i = 0; i < 5; i++) {
            try {
                authService.login(new LoginRequest("asha@example.com", "wrong guess " + i));
            } catch (UnauthorizedException | TooManyRequestsException ignored) {
                // expected: the fifth failure locks the account
            }
        }
        assertThat(loginAttempts.lockedFor("asha@example.com")).isPresent();

        authService.resetPassword(reset("654321", "a brand new phrase"));

        assertThat(loginAttempts.lockedFor("asha@example.com")).isEmpty();
    }
}
