package com.splitwise.service;

import com.splitwise.dto.AuthDtos.LoginRequest;
import com.splitwise.dto.AuthDtos.SignupRequest;
import com.splitwise.dto.AuthDtos.VerifyEmailRequest;
import com.splitwise.entity.RefreshToken;
import com.splitwise.entity.User;
import com.splitwise.exception.BadRequestException;
import com.splitwise.exception.EmailNotVerifiedException;
import com.splitwise.repository.RefreshTokenRepository;
import com.splitwise.repository.UserRepository;
import com.splitwise.security.JwtUtil;
import com.splitwise.security.LoginAttemptService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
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

// Sign-up creates an unverified account and a code; the code signs the user in.
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class AuthServiceVerificationTest {

    @Mock private UserRepository userRepository;
    @Mock private RefreshTokenRepository refreshTokenRepository;
    @Mock private PasswordEncoder passwordEncoder;
    @Mock private JwtUtil jwtUtil;
    @Mock private EmailVerificationService emailVerification;

    private AuthService authService;

    @BeforeEach
    void setUp() {
        authService = new AuthService(userRepository, refreshTokenRepository, passwordEncoder, jwtUtil,
                new LoginAttemptService(5, 15, 15), emailVerification);
        when(passwordEncoder.encode(anyString())).thenAnswer(i -> "hash:" + i.getArgument(0));
        when(passwordEncoder.matches(anyString(), anyString()))
                .thenAnswer(i -> ("hash:" + i.getArgument(0)).equals(i.getArgument(1)));
        when(userRepository.save(any(User.class))).thenAnswer(i -> {
            User u = i.getArgument(0);
            if (u.getId() == null) u.setId("u-new");
            return u;
        });
        when(emailVerification.issueCode(any(User.class))).thenReturn("123456");
        when(jwtUtil.generateAccessToken(anyString(), anyString())).thenReturn("access");
        when(jwtUtil.generateRefreshToken(anyString(), anyString())).thenReturn("refresh");
        when(refreshTokenRepository.save(any(RefreshToken.class))).thenAnswer(i -> i.getArgument(0));
    }

    private User existing(boolean verified) {
        User u = User.builder().id("u1").name("Old Name").email("asha@example.com")
                .passwordHash("hash:old password here").emailVerified(verified).build();
        when(userRepository.findByEmailNormalized("asha@example.com")).thenReturn(Optional.of(u));
        return u;
    }

    @Test
    void signupCreatesAnUnverifiedAccountAndACode_butNoSession() {
        AuthService.PendingVerification pending =
                authService.signup(new SignupRequest("Asha", "Asha@Example.com", "a long phrase"));

        assertThat(pending.email()).isEqualTo("asha@example.com");
        assertThat(pending.code()).isEqualTo("123456");
        ArgumentCaptor<User> saved = ArgumentCaptor.forClass(User.class);
        verify(userRepository).save(saved.capture());
        assertThat(saved.getValue().isEmailVerified()).isFalse();
        verify(jwtUtil, never()).generateAccessToken(anyString(), anyString());
    }

    @Test
    void signingUpAgainOverAnUnverifiedAttemptReplacesIt() {
        User old = existing(false);

        authService.signup(new SignupRequest("Asha New", "asha@example.com", "a brand new phrase"));

        assertThat(old.getName()).isEqualTo("Asha New");
        assertThat(old.getPasswordHash()).isEqualTo("hash:a brand new phrase");
        verify(emailVerification).issueCode(old);
    }

    @Test
    void signupForAVerifiedEmailIsRefused() {
        existing(true);
        assertThatThrownBy(() -> authService.signup(new SignupRequest("X", "asha@example.com", "a long phrase")))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("already exists");
        verify(emailVerification, never()).issueCode(any());
    }

    @Test
    void theRightCodeVerifiesAndSignsIn() {
        User u = existing(false);

        AuthService.IssuedSession session = authService.verifyEmail(new VerifyEmailRequest("asha@example.com", "123456"));

        verify(emailVerification).checkCode(u, "123456");
        assertThat(u.isEmailVerified()).isTrue();
        assertThat(session.accessToken()).isEqualTo("access");
    }

    @Test
    void aWrongCodeLeavesTheAccountUnverified() {
        User u = existing(false);
        doThrow(new BadRequestException("That code isn't right. 4 tries left."))
                .when(emailVerification).checkCode(eq(u), eq("000000"));

        assertThatThrownBy(() -> authService.verifyEmail(new VerifyEmailRequest("asha@example.com", "000000")))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("4 tries left");
        assertThat(u.isEmailVerified()).isFalse();
        verify(jwtUtil, never()).generateAccessToken(anyString(), anyString());
    }

    @Test
    void verifyingAnAlreadyVerifiedEmailSaysToLogIn() {
        existing(true);
        assertThatThrownBy(() -> authService.verifyEmail(new VerifyEmailRequest("asha@example.com", "123456")))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("Log in");
    }

    @Test
    void resendForAnUnknownOrVerifiedEmailDoesNothing() {
        assertThat(authService.resendCode("nobody@example.com")).isEmpty();
        existing(true);
        assertThat(authService.resendCode("asha@example.com")).isEmpty();
        verify(emailVerification, never()).issueCode(any());
    }

    @Test
    void resendForAPendingSignupIssuesANewCode() {
        existing(false);
        assertThat(authService.resendCode(" ASHA@example.com ")).get()
                .extracting(AuthService.PendingVerification::code).isEqualTo("123456");
    }

    @Test
    void loginWithTheRightPasswordButUnverifiedEmailIsRefused() {
        existing(false);
        assertThatThrownBy(() -> authService.login(new LoginRequest("asha@example.com", "old password here")))
                .isInstanceOf(EmailNotVerifiedException.class);
        verify(jwtUtil, never()).generateAccessToken(anyString(), anyString());
    }
}
