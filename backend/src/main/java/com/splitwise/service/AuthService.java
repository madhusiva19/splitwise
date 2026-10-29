package com.splitwise.service;

import com.splitwise.dto.AuthDtos.*;
import com.splitwise.entity.RefreshToken;
import com.splitwise.entity.User;
import com.splitwise.exception.BadRequestException;
import com.splitwise.exception.UnauthorizedException;
import com.splitwise.repository.RefreshTokenRepository;
import com.splitwise.repository.UserRepository;
import com.splitwise.security.JwtUtil;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.Base64;

@Service
@RequiredArgsConstructor
public class AuthService {

    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(AuthService.class);

    private final UserRepository userRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtUtil jwtUtil;

    // What a successful signup/login/refresh produces. The controller puts the tokens into
    // cookies and returns only the user part in the body.
    public record IssuedSession(String accessToken, String refreshToken, AuthResponse user) {}

    @Transactional
    public IssuedSession signup(SignupRequest req) {
        if (userRepository.existsByEmail(req.email())) {
            throw new BadRequestException("An account with this email already exists");
        }

        User user = User.builder()
                .name(req.name())
                .email(req.email())
                .passwordHash(passwordEncoder.encode(req.password()))
                .build();

        user = userRepository.save(user);

        return issueTokens(user);
    }

    @Transactional
    public IssuedSession login(LoginRequest req) {
        User user = userRepository.findByEmail(req.email())
                .orElseThrow(() -> new UnauthorizedException("Invalid email or password"));

        if (!passwordEncoder.matches(req.password(), user.getPasswordHash())) {
            throw new UnauthorizedException("Invalid email or password");
        }

        return issueTokens(user);
    }

    @Transactional
    public IssuedSession refresh(String refreshToken) {
        if (refreshToken == null || refreshToken.isBlank()) {
            throw new UnauthorizedException("No refresh token — please log in again");
        }
        String tokenHash = hash(refreshToken);

        RefreshToken stored = refreshTokenRepository.findByTokenHash(tokenHash)
                .orElseThrow(() -> new UnauthorizedException("Invalid refresh token"));

        if (stored.isRevoked() || stored.getExpiresAt().isBefore(Instant.now())) {
            throw new UnauthorizedException("Refresh token expired or revoked — please log in again");
        }

        if (!jwtUtil.isTokenValid(refreshToken)
                || !"REFRESH".equals(jwtUtil.extractTokenType(refreshToken))) {
            throw new UnauthorizedException("Invalid refresh token");
        }

        User user = stored.getUser();

        // rotate: revoke the old refresh token, issue a fresh pair
        stored.setRevoked(true);
        refreshTokenRepository.save(stored);

        return issueTokens(user);
    }

    // Revokes the refresh token if one was sent; a missing one is fine (the caller still clears
    // cookies), since logging out an already-logged-out browser shouldn't be an error.
    @Transactional
    public void logout(String refreshToken) {
        if (refreshToken == null || refreshToken.isBlank()) return;
        refreshTokenRepository.findByTokenHash(hash(refreshToken))
                .ifPresent(stored -> {
                    stored.setRevoked(true);
                    refreshTokenRepository.save(stored);
                });
    }

    private IssuedSession issueTokens(User user) {
        String accessToken = jwtUtil.generateAccessToken(user.getId(), user.getEmail());
        String refreshToken = jwtUtil.generateRefreshToken(user.getId(), user.getEmail());

        RefreshToken record = RefreshToken.builder()
                .user(user)
                .tokenHash(hash(refreshToken))
                .expiresAt(Instant.now().plusMillis(jwtUtil.getRefreshTokenExpirationMs()))
                .build();
        refreshTokenRepository.save(record);

        return new IssuedSession(accessToken, refreshToken,
                new AuthResponse(user.getId(), user.getName(), user.getEmail()));
    }

    // Refresh tokens are hashed before storage (same principle as password hashing) so a
    // DB read alone never leaks a usable token.
    private String hash(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hashed = digest.digest(value.getBytes());
            return Base64.getEncoder().encodeToString(hashed);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 not available", e);
        }
    }

    @org.springframework.scheduling.annotation.Scheduled(cron = "0 0 3 * * *") // run at 3 AM daily
    @Transactional
    public void cleanupTokens() {
        int deleted = refreshTokenRepository.deleteRevokedOrExpiredTokens(Instant.now());
        log.info("Cleaned up {} expired or revoked refresh tokens", deleted);
    }
}
