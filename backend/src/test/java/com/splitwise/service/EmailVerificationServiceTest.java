package com.splitwise.service;

import com.splitwise.entity.EmailVerificationCode;
import com.splitwise.entity.User;
import com.splitwise.entity.VerificationPurpose;
import com.splitwise.exception.BadRequestException;
import com.splitwise.exception.TooManyRequestsException;
import com.splitwise.repository.EmailVerificationCodeRepository;
import com.splitwise.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class EmailVerificationServiceTest {

    @Mock private EmailVerificationCodeRepository codeRepository;
    @Mock private UserRepository userRepository;

    private MutableClock clock;
    private EmailVerificationService service;
    private User user;
    private EmailVerificationCode stored; // the SIGNUP code the repository "holds"
    private EmailVerificationCode storedReset; // the PASSWORD_RESET one

    static final class MutableClock extends Clock {
        Instant now = Instant.parse("2026-11-11T10:00:00Z");
        @Override public ZoneOffset getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
        void advance(Duration d) { now = now.plus(d); }
    }

    @BeforeEach
    void setUp() {
        clock = new MutableClock();
        service = new EmailVerificationService(codeRepository, userRepository, Duration.ofMinutes(10), 5,
                Duration.ofSeconds(60), 5, Duration.ofDays(7), clock);
        user = User.builder().id("u1").name("Asha").email("asha@example.com").build();
        when(codeRepository.findForUpdate(eq("u1"), eq(VerificationPurpose.SIGNUP)))
                .thenAnswer(i -> Optional.ofNullable(stored));
        when(codeRepository.findForUpdate(eq("u1"), eq(VerificationPurpose.PASSWORD_RESET)))
                .thenAnswer(i -> Optional.ofNullable(storedReset));
        when(codeRepository.save(any(EmailVerificationCode.class))).thenAnswer(i -> {
            EmailVerificationCode c = i.getArgument(0);
            if (c.getPurpose() == VerificationPurpose.PASSWORD_RESET) storedReset = c; else stored = c;
            return c;
        });
    }

    @Test
    void issuesASixDigitCodeAndStoresOnlyItsHash() {
        String code = service.issueCode(user);

        assertThat(code).matches("\\d{6}");
        assertThat(stored.getCodeHash()).isNotEqualTo(code).isEqualTo(EmailVerificationService.hash("u1", code));
        assertThat(stored.getExpiresAt()).isEqualTo(clock.now.plus(Duration.ofMinutes(10)));
    }

    @Test
    void theRightCodeIsAcceptedOnceAndThenDeleted() {
        String code = service.issueCode(user);
        assertThatCode(() -> service.checkCode(user, code)).doesNotThrowAnyException();
        verify(codeRepository).delete(stored);
    }

    @Test
    void spacesInTheCodeAreIgnored() {
        String code = service.issueCode(user);
        assertThatCode(() -> service.checkCode(user, " " + code.substring(0, 3) + " " + code.substring(3) + " "))
                .doesNotThrowAnyException();
    }

    @Test
    void wrongCodesCountDownThenLockTheCode() {
        String code = service.issueCode(user);
        String wrong = code.equals("000000") ? "111111" : "000000";

        for (int left = 4; left >= 1; left--) {
            String expected = left + (left == 1 ? " try" : " tries") + " left";
            assertThatThrownBy(() -> service.checkCode(user, wrong))
                    .isInstanceOf(BadRequestException.class).hasMessageContaining(expected);
        }
        assertThatThrownBy(() -> service.checkCode(user, wrong)).hasMessageContaining("Too many wrong codes");
        // Even the right code no longer works.
        assertThatThrownBy(() -> service.checkCode(user, code)).hasMessageContaining("Too many wrong codes");
    }

    @Test
    void anExpiredCodeIsRefused() {
        String code = service.issueCode(user);
        clock.advance(Duration.ofMinutes(10));
        assertThatThrownBy(() -> service.checkCode(user, code)).hasMessageContaining("expired");
    }

    @Test
    void noCodeWaiting() {
        assertThatThrownBy(() -> service.checkCode(user, "123456")).hasMessageContaining("No code is waiting");
    }

    @Test
    void aNewCodeReplacesTheOldOne() {
        String first = service.issueCode(user);
        clock.advance(Duration.ofSeconds(61));
        String second = service.issueCode(user);
        assertThat(stored.getAttempts()).isZero();
        if (!first.equals(second)) {
            assertThatThrownBy(() -> service.checkCode(user, first)).isInstanceOf(BadRequestException.class);
        }
    }

    @Test
    void resendIsBlockedForAMinute() {
        service.issueCode(user);
        clock.advance(Duration.ofSeconds(30));
        assertThatThrownBy(() -> service.issueCode(user))
                .isInstanceOf(TooManyRequestsException.class).hasMessageContaining("31 seconds");
        clock.advance(Duration.ofSeconds(31));
        assertThatCode(() -> service.issueCode(user)).doesNotThrowAnyException();
    }

    @Test
    void atMostFiveCodesAnHour() {
        for (int i = 0; i < 5; i++) {
            service.issueCode(user);
            clock.advance(Duration.ofSeconds(61));
        }
        assertThatThrownBy(() -> service.issueCode(user)).hasMessageContaining("Try again in an hour");
        clock.advance(Duration.ofHours(1));
        assertThatCode(() -> service.issueCode(user)).doesNotThrowAnyException();
    }

    @Test
    void hashIsBoundToTheUser() {
        assertThat(EmailVerificationService.hash("u1", "123456")).isNotEqualTo(EmailVerificationService.hash("u2", "123456"));
    }

    @Test
    void signupAndResetCodesAreSeparate() {
        String signup = service.issueCode(user);
        // No cooldown across purposes: each has its own record.
        String reset = service.issueCode(user, VerificationPurpose.PASSWORD_RESET);

        assertThat(storedReset.getPurpose()).isEqualTo(VerificationPurpose.PASSWORD_RESET);
        if (!signup.equals(reset)) {
            assertThatThrownBy(() -> service.checkCode(user, VerificationPurpose.PASSWORD_RESET, signup))
                    .isInstanceOf(BadRequestException.class);
        }
        assertThatCode(() -> service.checkCode(user, VerificationPurpose.PASSWORD_RESET, reset))
                .doesNotThrowAnyException();
        assertThatCode(() -> service.checkCode(user, signup)).doesNotThrowAnyException();
    }
}
