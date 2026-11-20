package com.splitwise.service;

import com.splitwise.dto.AuthDtos.*;
import com.splitwise.entity.RefreshToken;
import com.splitwise.entity.User;
import com.splitwise.entity.VerificationPurpose;
import com.splitwise.exception.BadRequestException;
import com.splitwise.exception.EmailNotVerifiedException;
import com.splitwise.exception.UnauthorizedException;
import com.splitwise.repository.RefreshTokenRepository;
import com.splitwise.repository.UserRepository;
import com.splitwise.security.JwtUtil;
import com.splitwise.security.LoginAttemptService;
import com.splitwise.security.PasswordPolicy;
import com.splitwise.exception.TooManyRequestsException;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class AuthService {

    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(AuthService.class);

    private final UserRepository userRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtUtil jwtUtil;
    private final LoginAttemptService loginAttempts;
    private final EmailVerificationService emailVerification;

    // What a successful signup/login/refresh produces. The controller puts the tokens into
    // cookies and returns only the user part in the body.
    public record IssuedSession(String accessToken, String refreshToken, AuthResponse user) {}

    /** What the controller needs to email the code after this transaction has committed. */
    public record PendingVerification(String email, String name, String code) {}

    /**
     * Creates an unverified account and a sign-up code. No session yet: the user is signed in
     * only after entering the code ({@link #verifyEmail}).
     *
     * <p>Signing up again with an email that was never verified replaces that attempt (name,
     * password, new code). Nobody proved they own the address, so it isn't anyone's account
     * yet, and this stops a stranger "reserving" someone else's email.
     */
    @Transactional
    public PendingVerification signup(SignupRequest req) {
        String email = normalizeEmail(req.email());
        PasswordPolicy.validate(req.password(), email);

        Optional<User> existing = userRepository.findByEmailNormalized(email);
        if (existing.isPresent() && existing.get().isEmailVerified()) {
            throw new BadRequestException("An account with this email already exists");
        }
        if (existing.isEmpty() && userRepository.existsByEmailIgnoreCase(email)) {
            // Two old rows differing only in case: refuse rather than guess.
            throw new BadRequestException("An account with this email already exists");
        }

        User user = existing.orElseGet(() -> User.builder().email(email).build());
        user.setName(req.name().trim());
        user.setPasswordHash(passwordEncoder.encode(req.password()));
        user.setEmailVerified(false);
        user = userRepository.save(user);

        String code = emailVerification.issueCode(user);
        return new PendingVerification(user.getEmail(), user.getName(), code);
    }

    /**
     * Checks the emailed code; on success marks the email verified and signs the user in.
     * noRollbackFor: a wrong guess is counted (EmailVerificationService) and must stay counted.
     */
    @Transactional(noRollbackFor = BadRequestException.class)
    public IssuedSession verifyEmail(VerifyEmailRequest req) {
        User user = userRepository.findByEmailNormalized(normalizeEmail(req.email()))
                .orElseThrow(() -> new BadRequestException("No sign-up is waiting for this email. Sign up first."));
        if (user.isEmailVerified()) {
            throw new BadRequestException("This email is already verified. Log in instead.");
        }

        emailVerification.checkCode(user, req.code());

        user.setEmailVerified(true);
        userRepository.save(user);
        log.info("Email verified for user {}", user.getId());
        return issueTokens(user);
    }

    /**
     * A new code for an unverified sign-up. Empty when there's nothing to resend (unknown or
     * already verified email); the controller answers the same way either way, so this can't
     * be used to find out which emails have accounts.
     */
    @Transactional
    public Optional<PendingVerification> resendCode(String rawEmail) {
        Optional<User> user = userRepository.findByEmailNormalized(normalizeEmail(rawEmail))
                .filter(u -> !u.isEmailVerified());
        if (user.isEmpty()) return Optional.empty();
        String code = emailVerification.issueCode(user.get());
        return Optional.of(new PendingVerification(user.get().getEmail(), user.get().getName(), code));
    }

    /**
     * A password reset code for a verified account. Empty for unknown or unverified emails; the
     * controller answers the same either way, so this can't be used to find out who has an account.
     *
     * @throws TooManyRequestsException if a reset code was sent too recently or too often this hour
     */
    @Transactional
    public Optional<PendingVerification> requestPasswordReset(String rawEmail) {
        Optional<User> user = userRepository.findByEmailNormalized(normalizeEmail(rawEmail))
                .filter(User::isEmailVerified);
        if (user.isEmpty()) return Optional.empty();
        String code = emailVerification.issueCode(user.get(), VerificationPurpose.PASSWORD_RESET);
        return Optional.of(new PendingVerification(user.get().getEmail(), user.get().getName(), code));
    }

    /** Who to send the "your password was changed" notice to, once the reset has committed. */
    public record PasswordChanged(String email, String name) {}

    /**
     * Sets a new password with an emailed reset code, then signs the account out everywhere:
     * whoever forgot (or stole) the old password loses every session, and the per-account
     * sign-in lock is lifted. The user then logs in with the new password.
     *
     * <p>noRollbackFor: a wrong guess is counted and must stay counted (as in verifyEmail).
     */
    @Transactional(noRollbackFor = BadRequestException.class)
    public PasswordChanged resetPassword(ResetPasswordRequest req) {
        String email = normalizeEmail(req.email());
        // Checked before the code, so a rejected password doesn't use up the code, and before
        // looking up the account, so the answer is the same whether or not the email exists.
        PasswordPolicy.validate(req.newPassword(), email);

        User user = userRepository.findByEmailNormalized(email)
                .filter(User::isEmailVerified)
                .orElseThrow(() -> new BadRequestException("No code is waiting for this email. Ask for a new one."));

        emailVerification.checkCode(user, VerificationPurpose.PASSWORD_RESET, req.code());

        Instant now = Instant.now();
        user.setPasswordHash(passwordEncoder.encode(req.newPassword()));
        user.setSessionsRevokedAt(now);
        userRepository.save(user);
        int revoked = refreshTokenRepository.revokeAllForUser(user.getId(), now);
        loginAttempts.recordSuccess(email);
        log.info("Password reset for user {} ({} active session(s) ended)", user.getId(), revoked);
        return new PasswordChanged(user.getEmail(), user.getName());
    }

    // noRollbackFor: nothing here writes on failure today, but a failed login must never undo
    // bookkeeping done before the exception (as with refresh).
    @Transactional(noRollbackFor = {UnauthorizedException.class, TooManyRequestsException.class,
            EmailNotVerifiedException.class})
    public IssuedSession login(LoginRequest req) {
        String email = normalizeEmail(req.email());

        loginAttempts.lockedFor(email).ifPresent(remaining -> {
            throw new TooManyRequestsException("Too many failed sign-in attempts. Try again in "
                    + LoginAttemptService.describe(remaining) + ".");
        });

        Optional<User> found = userRepository.findByEmailNormalized(email);
        // BCrypt ignores everything past 72 bytes; no stored password is that long, so treat it
        // as a wrong password instead of letting a truncated prefix match.
        boolean passwordOk;
        if (PasswordPolicy.exceedsBcryptLimit(req.password())) {
            passwordOk = false;
        } else if (found.isPresent()) {
            passwordOk = passwordEncoder.matches(req.password(), found.get().getPasswordHash());
        } else {
            // Same BCrypt work as for a real account, so response time doesn't reveal whether
            // the email is registered.
            passwordEncoder.matches(req.password(), dummyHash());
            passwordOk = false;
        }

        if (!passwordOk) {
            Optional<java.time.Duration> lockedNow = loginAttempts.recordFailure(email);
            if (lockedNow.isPresent()) {
                log.warn("Sign-in locked for {} after repeated failures", email);
                throw new TooManyRequestsException("Too many failed sign-in attempts. Try again in "
                        + LoginAttemptService.describe(lockedNow.get()) + ".");
            }
            throw new UnauthorizedException("Invalid email or password");
        }

        loginAttempts.recordSuccess(email);
        // Only said after the right password, so it doesn't reveal anything to a guesser.
        if (!found.get().isEmailVerified()) {
            throw new EmailNotVerifiedException();
        }
        return issueTokens(found.get());
    }

    // A real hash (of a random string nobody knows) from the same encoder, used to burn the same
    // time on logins for unknown emails as for real ones. Made once, on first use.
    private volatile String dummyHash;

    private String dummyHash() {
        String h = dummyHash;
        if (h == null) {
            h = passwordEncoder.encode(UUID.randomUUID().toString());
            dummyHash = h;
        }
        return h;
    }

    static String normalizeEmail(String email) {
        return email == null ? null : email.trim().toLowerCase(java.util.Locale.ROOT);
    }

    /**
     * Rotates a refresh token. Each login starts a token family; every rotation stays in it.
     *
     * <p>Reuse detection: presenting a token that was already rotated means two parties hold
     * copies of it (one of them likely stolen), so every still-active token in the family is
     * revoked and both have to log in again. A replay within {@link #ROTATION_GRACE} of the
     * rotation is treated as the benign race of two tabs refreshing at once: rejected, but the
     * family is left alone (the other tab already holds the new cookie).
     *
     * <p>{@code noRollbackFor}: the family revocation must commit even though we then reject the
     * request with a 401.
     */
    @Transactional(noRollbackFor = UnauthorizedException.class)
    public IssuedSession refresh(String refreshToken) {
        if (refreshToken == null || refreshToken.isBlank()) {
            throw new UnauthorizedException("No refresh token — please log in again");
        }
        String tokenHash = hash(refreshToken);
        Instant now = Instant.now();

        RefreshToken stored = refreshTokenRepository.findByTokenHashForUpdate(tokenHash)
                .orElseThrow(() -> new UnauthorizedException("Invalid refresh token"));

        if (stored.getExpiresAt().isBefore(now)) {
            throw new UnauthorizedException("Refresh token expired — please log in again");
        }

        if (stored.isRevoked()) {
            if (stored.getRevokedAt() != null && stored.getRevokedAt().isAfter(now.minus(ROTATION_GRACE))) {
                throw new com.splitwise.exception.RefreshRaceException("Refresh token was just rotated");
            }
            int revoked = refreshTokenRepository.revokeFamily(stored.getFamilyId(), now);
            log.warn("Refresh token reuse detected for user {} (family {}); revoked {} active token(s)",
                    stored.getUser().getId(), stored.getFamilyId(), revoked);
            throw new UnauthorizedException("Your session was ended for security reasons — please log in again");
        }

        if (!jwtUtil.isTokenValid(refreshToken)
                || !"REFRESH".equals(jwtUtil.extractTokenType(refreshToken))) {
            throw new UnauthorizedException("Invalid refresh token");
        }

        User user = stored.getUser();

        // rotate: revoke the old refresh token, issue a fresh pair in the same family
        stored.revoke(now);
        refreshTokenRepository.save(stored);

        return issueTokens(user, stored.getFamilyId());
    }

    static final java.time.Duration ROTATION_GRACE = java.time.Duration.ofSeconds(10);

    // Revokes the refresh token if one was sent; a missing one is fine (the caller still clears
    // cookies), since logging out an already-logged-out browser shouldn't be an error.
    @Transactional
    public void logout(String refreshToken) {
        if (refreshToken == null || refreshToken.isBlank()) return;
        refreshTokenRepository.findByTokenHash(hash(refreshToken))
                .ifPresent(stored -> refreshTokenRepository.revokeFamily(stored.getFamilyId(), Instant.now()));
    }

    /**
     * "Log out of all devices": every refresh token is revoked, and access tokens issued before
     * now stop working at once (JwtAuthFilter checks sessionsRevokedAt), so a stolen session
     * can't keep going for the rest of its 15 minutes.
     */
    @Transactional
    public void logoutEverywhere(String userId) {
        Instant now = Instant.now();
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new UnauthorizedException("Account not found"));
        user.setSessionsRevokedAt(now);
        userRepository.save(user);
        int revoked = refreshTokenRepository.revokeAllForUser(userId, now);
        log.info("User {} logged out of all devices ({} active session(s) ended)", userId, revoked);
    }

    /**
     * Changes the password of a signed-in user. The current password is required, so a session
     * left open on someone else's computer can't be used to take the account over. Wrong guesses
     * count towards the same per-account lock as sign-in. Afterwards every other session ends
     * (all refresh tokens revoked, earlier access tokens refused) and this device gets a fresh
     * session.
     *
     * <p>A wrong current password is a 400, not a 401: the user is still signed in, and the
     * frontend treats 401 as "session expired".
     */
    @Transactional(noRollbackFor = {BadRequestException.class, TooManyRequestsException.class})
    public ChangedPassword changePassword(String userId, ChangePasswordRequest req) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new UnauthorizedException("Account not found"));
        String email = normalizeEmail(user.getEmail());

        loginAttempts.lockedFor(email).ifPresent(remaining -> {
            throw new TooManyRequestsException("Too many wrong passwords. Try again in "
                    + LoginAttemptService.describe(remaining) + ".");
        });

        boolean currentOk = !PasswordPolicy.exceedsBcryptLimit(req.currentPassword())
                && passwordEncoder.matches(req.currentPassword(), user.getPasswordHash());
        if (!currentOk) {
            Optional<java.time.Duration> lockedNow = loginAttempts.recordFailure(email);
            if (lockedNow.isPresent()) {
                log.warn("Password change locked for user {} after repeated wrong passwords", userId);
                throw new TooManyRequestsException("Too many wrong passwords. Try again in "
                        + LoginAttemptService.describe(lockedNow.get()) + ".");
            }
            throw new BadRequestException("Your current password isn't right.");
        }
        loginAttempts.recordSuccess(email);

        PasswordPolicy.validate(req.newPassword(), email);
        if (passwordEncoder.matches(req.newPassword(), user.getPasswordHash())) {
            throw new BadRequestException("Choose a password different from your current one.");
        }

        Instant now = Instant.now();
        user.setPasswordHash(passwordEncoder.encode(req.newPassword()));
        user.setSessionsRevokedAt(now);
        userRepository.save(user);
        int revoked = refreshTokenRepository.revokeAllForUser(userId, now);
        log.info("User {} changed their password ({} session(s) ended)", userId, revoked);

        // Issued after the revocation, so this device stays signed in. The access token's
        // issued-at (whole seconds) is not before sessionsRevokedAt truncated to seconds.
        return new ChangedPassword(issueTokens(user), new PasswordChanged(user.getEmail(), user.getName()));
    }

    /** A fresh session for this device, plus who to send the "password changed" notice to. */
    public record ChangedPassword(IssuedSession session, PasswordChanged notice) {}

    private IssuedSession issueTokens(User user) {
        return issueTokens(user, UUID.randomUUID().toString());
    }

    private IssuedSession issueTokens(User user, String familyId) {
        String accessToken = jwtUtil.generateAccessToken(user.getId(), user.getEmail());
        String refreshToken = jwtUtil.generateRefreshToken(user.getId(), user.getEmail());

        RefreshToken record = RefreshToken.builder()
                .user(user)
                .familyId(familyId)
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
        int deleted = refreshTokenRepository.deleteExpiredTokens(Instant.now());
        log.info("Cleaned up {} expired refresh tokens", deleted);
    }
}
