package com.splitwise.service;

import com.splitwise.entity.RefreshToken;
import com.splitwise.entity.User;
import com.splitwise.exception.UnauthorizedException;
import com.splitwise.repository.RefreshTokenRepository;
import com.splitwise.repository.UserRepository;
import com.splitwise.security.JwtUtil;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

// Refresh-token rotation, token families and reuse detection. Pure unit tests: the repository
// and JwtUtil are mocked, so these check AuthService's decisions, not the SQL.
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class AuthServiceRefreshTest {

    @Mock private UserRepository userRepository;
    @Mock private RefreshTokenRepository refreshTokenRepository;
    @Mock private PasswordEncoder passwordEncoder;
    @Mock private JwtUtil jwtUtil;
    @Mock private EmailVerificationService emailVerification;

    private AuthService authService;
    private User user;
    private final AtomicInteger tokenCounter = new AtomicInteger();

    @BeforeEach
    void setUp() {
        authService = new AuthService(userRepository, refreshTokenRepository, passwordEncoder, jwtUtil,
                new com.splitwise.security.LoginAttemptService(5, 15, 15), emailVerification);
        user = User.builder().id("u1").name("Asha").email("asha@example.com").passwordHash("hash").emailVerified(true).build();

        when(jwtUtil.generateAccessToken(anyString(), anyString())).thenAnswer(i -> "access-" + tokenCounter.incrementAndGet());
        when(jwtUtil.generateRefreshToken(anyString(), anyString())).thenAnswer(i -> "refresh-" + tokenCounter.incrementAndGet());
        when(jwtUtil.getRefreshTokenExpirationMs()).thenReturn(604_800_000L);
        when(jwtUtil.isTokenValid(anyString())).thenReturn(true);
        when(jwtUtil.extractTokenType(anyString())).thenReturn("REFRESH");
        when(refreshTokenRepository.save(any(RefreshToken.class))).thenAnswer(i -> i.getArgument(0));
    }

    private RefreshToken stored(String familyId, boolean revoked, Instant revokedAt) {
        return RefreshToken.builder()
                .id("rt-1").user(user).familyId(familyId).tokenHash("h")
                .expiresAt(Instant.now().plus(7, ChronoUnit.DAYS))
                .revoked(revoked).revokedAt(revokedAt)
                .build();
    }

    private void tokenLookupReturns(RefreshToken token) {
        when(refreshTokenRepository.findByTokenHashForUpdate(anyString())).thenReturn(Optional.of(token));
    }

    @Test
    void loginStartsANewFamily() {
        when(userRepository.findByEmailNormalized("asha@example.com")).thenReturn(Optional.of(user));
        when(passwordEncoder.matches("pw", "hash")).thenReturn(true);

        authService.login(new com.splitwise.dto.AuthDtos.LoginRequest("asha@example.com", "pw"));

        ArgumentCaptor<RefreshToken> saved = ArgumentCaptor.forClass(RefreshToken.class);
        verify(refreshTokenRepository).save(saved.capture());
        assertThat(saved.getValue().getFamilyId()).isNotBlank();
        assertThat(saved.getValue().isRevoked()).isFalse();
    }

    @Test
    void refreshRotatesWithinTheSameFamily() {
        RefreshToken current = stored("fam-1", false, null);
        tokenLookupReturns(current);

        AuthService.IssuedSession session = authService.refresh("refresh-old");

        assertThat(session.refreshToken()).startsWith("refresh-");
        assertThat(current.isRevoked()).isTrue();
        assertThat(current.getRevokedAt()).isNotNull();
        ArgumentCaptor<RefreshToken> saved = ArgumentCaptor.forClass(RefreshToken.class);
        verify(refreshTokenRepository, org.mockito.Mockito.times(2)).save(saved.capture());
        RefreshToken issued = saved.getAllValues().get(1);
        assertThat(issued.getFamilyId()).isEqualTo("fam-1");
        assertThat(issued.isRevoked()).isFalse();
        verify(refreshTokenRepository, never()).revokeFamily(anyString(), any());
    }

    @Test
    void replayingARotatedTokenRevokesTheWholeFamily() {
        tokenLookupReturns(stored("fam-1", true, Instant.now().minus(5, ChronoUnit.MINUTES)));

        assertThatThrownBy(() -> authService.refresh("refresh-stolen"))
                .isInstanceOf(UnauthorizedException.class)
                .hasMessageContaining("security");

        verify(refreshTokenRepository).revokeFamily(eq("fam-1"), any(Instant.class));
        verify(jwtUtil, never()).generateRefreshToken(anyString(), anyString());
    }

    @Test
    void replayWithinTheGraceWindowIsRejectedButLeavesTheFamilyAlone() {
        // Two tabs refreshing with the same cookie a moment apart.
        tokenLookupReturns(stored("fam-1", true, Instant.now().minusSeconds(2)));

        assertThatThrownBy(() -> authService.refresh("refresh-old"))
                .isInstanceOf(UnauthorizedException.class);

        verify(refreshTokenRepository, never()).revokeFamily(anyString(), any());
    }

    @Test
    void expiredTokenIsRejectedWithoutTouchingTheFamily() {
        RefreshToken expired = stored("fam-1", false, null);
        expired.setExpiresAt(Instant.now().minusSeconds(1));
        tokenLookupReturns(expired);

        assertThatThrownBy(() -> authService.refresh("refresh-old"))
                .isInstanceOf(UnauthorizedException.class)
                .hasMessageContaining("expired");
        verify(refreshTokenRepository, never()).revokeFamily(anyString(), any());
    }

    @Test
    void unknownTokenIsRejected() {
        when(refreshTokenRepository.findByTokenHashForUpdate(anyString())).thenReturn(Optional.empty());

        assertThatThrownBy(() -> authService.refresh("refresh-forged"))
                .isInstanceOf(UnauthorizedException.class)
                .hasMessage("Invalid refresh token");
    }

    @Test
    void logoutRevokesTheFamily() {
        when(refreshTokenRepository.findByTokenHash(anyString())).thenReturn(Optional.of(stored("fam-9", false, null)));

        authService.logout("refresh-current");

        verify(refreshTokenRepository).revokeFamily(eq("fam-9"), any(Instant.class));
    }

    @Test
    void reuseRevocationIsNotRolledBackByThe401() throws NoSuchMethodException {
        Transactional tx = AuthService.class.getMethod("refresh", String.class).getAnnotation(Transactional.class);
        assertThat(tx).isNotNull();
        assertThat(tx.noRollbackFor()).contains(UnauthorizedException.class);
    }
}
