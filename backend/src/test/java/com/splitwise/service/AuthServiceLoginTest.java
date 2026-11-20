package com.splitwise.service;

import com.splitwise.dto.AuthDtos.LoginRequest;
import com.splitwise.dto.AuthDtos.SignupRequest;
import com.splitwise.entity.RefreshToken;
import com.splitwise.entity.User;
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
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

// Sign-in lockout, password rules at sign-up, and email normalisation.
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class AuthServiceLoginTest {

    @Mock private UserRepository userRepository;
    @Mock private RefreshTokenRepository refreshTokenRepository;
    @Mock private PasswordEncoder passwordEncoder;
    @Mock private JwtUtil jwtUtil;
    @Mock private EmailVerificationService emailVerification;

    private AuthService authService;
    private User user;

    @BeforeEach
    void setUp() {
        authService = new AuthService(userRepository, refreshTokenRepository, passwordEncoder, jwtUtil,
                new LoginAttemptService(5, 15, 15), emailVerification);
        user = User.builder().id("u1").name("Asha").email("asha@example.com").passwordHash("hash").emailVerified(true).build();

        when(userRepository.findByEmailNormalized("asha@example.com")).thenReturn(Optional.of(user));
        when(passwordEncoder.matches("right-password", "hash")).thenReturn(true);
        when(passwordEncoder.encode(anyString())).thenReturn("dummy-hash");
        when(jwtUtil.generateAccessToken(anyString(), anyString())).thenReturn("access");
        when(jwtUtil.generateRefreshToken(anyString(), anyString())).thenReturn("refresh");
        when(refreshTokenRepository.save(any(RefreshToken.class))).thenAnswer(i -> i.getArgument(0));
        when(userRepository.save(any(User.class))).thenAnswer(i -> {
            User u = i.getArgument(0);
            if (u.getId() == null) u.setId("new-user");
            return u;
        });
    }

    private void wrong(String email) {
        assertThatThrownBy(() -> authService.login(new LoginRequest(email, "wrong-password")))
                .isInstanceOfAny(UnauthorizedException.class, TooManyRequestsException.class);
    }

    @Test
    void fifthWrongPasswordLocksAndEvenTheRightOneIsRefused() {
        for (int i = 0; i < 4; i++) {
            assertThatThrownBy(() -> authService.login(new LoginRequest("asha@example.com", "wrong-password")))
                    .isInstanceOf(UnauthorizedException.class);
        }
        assertThatThrownBy(() -> authService.login(new LoginRequest("asha@example.com", "wrong-password")))
                .isInstanceOf(TooManyRequestsException.class)
                .hasMessageContaining("15 minutes");

        assertThatThrownBy(() -> authService.login(new LoginRequest("asha@example.com", "right-password")))
                .isInstanceOf(TooManyRequestsException.class);
        verify(jwtUtil, never()).generateAccessToken(anyString(), anyString());
    }

    @Test
    void successBeforeTheLimitResetsTheCount() {
        for (int i = 0; i < 4; i++) wrong("asha@example.com");
        authService.login(new LoginRequest("asha@example.com", "right-password"));
        for (int i = 0; i < 4; i++) {
            assertThatThrownBy(() -> authService.login(new LoginRequest("asha@example.com", "wrong-password")))
                    .isInstanceOf(UnauthorizedException.class);
        }
    }

    @Test
    void unknownEmailsLockTheSameWaySoLockoutsDontRevealAccounts() {
        for (int i = 0; i < 4; i++) wrong("nobody@example.com");
        assertThatThrownBy(() -> authService.login(new LoginRequest("nobody@example.com", "wrong-password")))
                .isInstanceOf(TooManyRequestsException.class);
        // ...and an unknown email still costs a BCrypt check, like a real one.
        verify(passwordEncoder, org.mockito.Mockito.atLeastOnce()).matches(eq("wrong-password"), eq("dummy-hash"));
    }

    @Test
    void loginIgnoresEmailCaseAndSpaces() {
        AuthService.IssuedSession s = authService.login(new LoginRequest("  Asha@Example.COM ", "right-password"));
        assertThat(s.user().userId()).isEqualTo("u1");
    }

    @Test
    void passwordOver72BytesNeverMatches() {
        String longPw = "right-password" + "x".repeat(80);
        when(passwordEncoder.matches(longPw, "hash")).thenReturn(true); // what BCrypt truncation would do
        assertThatThrownBy(() -> authService.login(new LoginRequest("asha@example.com", longPw)))
                .isInstanceOf(UnauthorizedException.class);
    }

    @Test
    void signupStoresTheEmailLowercased() {
        when(userRepository.existsByEmailIgnoreCase("new@example.com")).thenReturn(false);

        authService.signup(new SignupRequest(" Nila ", " New@Example.com ", "a-long-unique-pass"));

        ArgumentCaptor<User> saved = ArgumentCaptor.forClass(User.class);
        verify(userRepository).save(saved.capture());
        assertThat(saved.getValue().getEmail()).isEqualTo("new@example.com");
        assertThat(saved.getValue().getName()).isEqualTo("Nila");
    }

    @Test
    void signupRejectsADuplicateInAnyCase() {
        when(userRepository.existsByEmailIgnoreCase("asha@example.com")).thenReturn(true);
        assertThatThrownBy(() -> authService.signup(new SignupRequest("A", "ASHA@example.com", "a-long-unique-pass")))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("already exists");
    }

    @Test
    void signupAppliesThePasswordRules() {
        assertThatThrownBy(() -> authService.signup(new SignupRequest("A", "x@example.com", "password123")))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("too common");
        verify(userRepository, never()).save(any());
    }
}
