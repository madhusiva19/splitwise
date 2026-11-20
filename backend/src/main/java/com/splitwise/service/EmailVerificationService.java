package com.splitwise.service;

import com.splitwise.entity.EmailVerificationCode;
import com.splitwise.entity.User;
import com.splitwise.entity.VerificationPurpose;
import com.splitwise.exception.BadRequestException;
import com.splitwise.exception.TooManyRequestsException;
import com.splitwise.repository.EmailVerificationCodeRepository;
import com.splitwise.repository.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;

/**
 * One-time emailed codes (6 digits) for sign-up and password reset, one live code per user and
 * purpose. Only a hash is stored. Limits:
 * <ul>
 *   <li>a code expires after {@code ttl} (default 10 minutes);</li>
 *   <li>{@code maxAttempts} wrong guesses (default 5) kill the code;</li>
 *   <li>a new code at most every {@code resendCooldown} (default 60 s) and at most
 *       {@code maxSendsPerHour} (default 5) per hour.</li>
 * </ul>
 * Together with the per-IP limit on /api/auth/** that is at most 25 guesses an hour against a
 * million possible codes.
 */
@Service
public class EmailVerificationService {

    private static final Logger log = LoggerFactory.getLogger(EmailVerificationService.class);
    private static final SecureRandom RANDOM = new SecureRandom();

    private final EmailVerificationCodeRepository codeRepository;
    private final UserRepository userRepository;
    private final Duration ttl;
    private final int maxAttempts;
    private final Duration resendCooldown;
    private final int maxSendsPerHour;
    private final Duration unverifiedAccountLifetime;
    private final Clock clock;

    @Autowired
    public EmailVerificationService(EmailVerificationCodeRepository codeRepository,
                                    UserRepository userRepository,
                                    @Value("${app.verification.code-ttl-minutes:10}") long ttlMinutes,
                                    @Value("${app.verification.max-attempts:5}") int maxAttempts,
                                    @Value("${app.verification.resend-cooldown-seconds:60}") long cooldownSeconds,
                                    @Value("${app.verification.max-sends-per-hour:5}") int maxSendsPerHour,
                                    @Value("${app.verification.unverified-account-days:7}") long unverifiedDays) {
        this(codeRepository, userRepository, Duration.ofMinutes(ttlMinutes), maxAttempts,
                Duration.ofSeconds(cooldownSeconds), maxSendsPerHour, Duration.ofDays(unverifiedDays), Clock.systemUTC());
    }

    EmailVerificationService(EmailVerificationCodeRepository codeRepository, UserRepository userRepository,
                             Duration ttl, int maxAttempts, Duration resendCooldown, int maxSendsPerHour,
                             Duration unverifiedAccountLifetime, Clock clock) {
        this.codeRepository = codeRepository;
        this.userRepository = userRepository;
        this.ttl = ttl;
        this.maxAttempts = maxAttempts;
        this.resendCooldown = resendCooldown;
        this.maxSendsPerHour = maxSendsPerHour;
        this.unverifiedAccountLifetime = unverifiedAccountLifetime;
        this.clock = clock;
    }

    public long ttlMinutes() {
        return ttl.toMinutes();
    }

    public long resendCooldownSeconds() {
        return resendCooldown.toSeconds();
    }

    /**
     * Creates (or replaces) the user's code and returns it in plain text, for the email only.
     * Runs inside the caller's transaction.
     *
     * @throws TooManyRequestsException if a code was sent too recently or too often this hour
     */
    @Transactional
    public String issueCode(User user) {
        return issueCode(user, VerificationPurpose.SIGNUP);
    }

    @Transactional
    public String issueCode(User user, VerificationPurpose purpose) {
        Instant now = clock.instant();
        EmailVerificationCode record = codeRepository.findForUpdate(user.getId(), purpose).orElse(null);

        if (record == null) {
            record = EmailVerificationCode.builder()
                    .user(user)
                    .purpose(purpose)
                    .sendsWindowStart(now)
                    .sendsInWindow(1)
                    .build();
        } else {
            Duration sinceLast = Duration.between(record.getLastSentAt(), now);
            if (sinceLast.compareTo(resendCooldown) < 0) {
                long wait = resendCooldown.minus(sinceLast).toSeconds() + 1;
                throw new TooManyRequestsException("Please wait " + wait + " seconds before asking for another code.");
            }
            if (Duration.between(record.getSendsWindowStart(), now).compareTo(Duration.ofHours(1)) >= 0) {
                record.setSendsWindowStart(now);
                record.setSendsInWindow(1);
            } else if (record.getSendsInWindow() >= maxSendsPerHour) {
                throw new TooManyRequestsException("Too many codes requested. Try again in an hour.");
            } else {
                record.setSendsInWindow(record.getSendsInWindow() + 1);
            }
        }

        String code = String.format("%06d", RANDOM.nextInt(1_000_000));
        record.setCodeHash(hash(user.getId(), code));
        record.setExpiresAt(now.plus(ttl));
        record.setAttempts(0);
        record.setLastSentAt(now);
        codeRepository.save(record);
        return code;
    }

    /**
     * Checks a code. On success the code is deleted; on a wrong guess the attempt is counted
     * (the caller's transaction must not roll that back: see AuthService.verifyEmail).
     *
     * @throws BadRequestException with a message fit to show the user
     */
    @Transactional(noRollbackFor = BadRequestException.class)
    public void checkCode(User user, String submitted) {
        checkCode(user, VerificationPurpose.SIGNUP, submitted);
    }

    @Transactional(noRollbackFor = BadRequestException.class)
    public void checkCode(User user, VerificationPurpose purpose, String submitted) {
        EmailVerificationCode record = codeRepository.findForUpdate(user.getId(), purpose)
                .orElseThrow(() -> new BadRequestException("No code is waiting for this email. Ask for a new one."));

        if (!clock.instant().isBefore(record.getExpiresAt())) {
            throw new BadRequestException("This code has expired. Ask for a new one.");
        }
        if (record.getAttempts() >= maxAttempts) {
            throw new BadRequestException("Too many wrong codes. Ask for a new one.");
        }

        String cleaned = submitted == null ? "" : submitted.replaceAll("\\s", "");
        boolean matches = cleaned.matches("\\d{6}")
                && MessageDigest.isEqual(
                        record.getCodeHash().getBytes(StandardCharsets.UTF_8),
                        hash(user.getId(), cleaned).getBytes(StandardCharsets.UTF_8));

        if (!matches) {
            record.setAttempts(record.getAttempts() + 1);
            codeRepository.save(record);
            int left = maxAttempts - record.getAttempts();
            throw new BadRequestException(left > 0
                    ? "That code isn't right. " + left + (left == 1 ? " try" : " tries") + " left."
                    : "Too many wrong codes. Ask for a new one.");
        }

        codeRepository.delete(record);
    }

    // Bound to the user, so a code's hash is useless for any other account.
    static String hash(String userId, String code) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest((userId + ":" + code).getBytes(StandardCharsets.UTF_8));
            return Base64.getEncoder().encodeToString(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 not available", e);
        }
    }

    /** Daily: sign-ups never verified are removed, freeing the email for its real owner. */
    @Scheduled(cron = "0 30 3 * * *")
    @Transactional
    public void deleteStaleUnverifiedAccounts() {
        int deleted = userRepository.deleteUnverifiedCreatedBefore(clock.instant().minus(unverifiedAccountLifetime));
        if (deleted > 0) log.info("Deleted {} unverified sign-up(s)", deleted);
    }
}
