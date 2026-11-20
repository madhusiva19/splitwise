package com.splitwise.security;

import com.splitwise.exception.BadRequestException;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PasswordPolicyTest {

    @Test
    void acceptsAReasonablePassword() {
        assertThatCode(() -> PasswordPolicy.validate("correct horse battery", "a@example.com")).doesNotThrowAnyException();
    }

    @Test
    void rejectsShortPasswords() {
        assertThatThrownBy(() -> PasswordPolicy.validate("short", "a@example.com"))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("at least 8");
    }

    @Test
    void acceptsExactly72BytesAndRejects73() {
        assertThatCode(() -> PasswordPolicy.validate("a".repeat(72), null)).doesNotThrowAnyException();
        assertThatThrownBy(() -> PasswordPolicy.validate("a".repeat(73), null))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("too long");
    }

    @Test
    void countsBytesNotCharacters() {
        // 30 Sinhala letters = 90 UTF-8 bytes: over BCrypt's limit despite being only 30 characters.
        String sinhala = "අ".repeat(30);
        assertThatThrownBy(() -> PasswordPolicy.validate(sinhala, null))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("too long");
    }

    @Test
    void rejectsCommonPasswordsCaseInsensitively() {
        assertThatThrownBy(() -> PasswordPolicy.validate("Password123", null))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("too common");
        assertThatThrownBy(() -> PasswordPolicy.validate("12345678", null))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void rejectsTheEmailItself() {
        assertThatThrownBy(() -> PasswordPolicy.validate("Asha@Example.com", "asha@example.com"))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("email");
    }
}
