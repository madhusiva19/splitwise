package com.splitwise.security;

import com.splitwise.exception.BadRequestException;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Set;

/**
 * Rules for new passwords (sign-up now; change and reset later).
 *
 * <ul>
 *   <li>At least 8 characters.</li>
 *   <li>At most 72 bytes in UTF-8. BCrypt only looks at the first 72 bytes, so anything longer
 *       would be silently cut short: two different long passwords sharing their first 72
 *       bytes would both work.</li>
 *   <li>Not one of the most common passwords, and not the account's own email address.</li>
 * </ul>
 *
 * Deliberately no "must contain a digit and a symbol" rules: they push people towards
 * predictable patterns (Password1!) without making passwords meaningfully stronger.
 */
public final class PasswordPolicy {

    public static final int MIN_LENGTH = 8;
    public static final int MAX_BYTES = 72;

    // Common passwords that pass the length rule (from public breach top-lists). Compared
    // case-insensitively.
    private static final Set<String> COMMON = Set.of(
            "password", "password1", "password12", "password123", "password1234", "passw0rd",
            "p@ssw0rd", "p@ssword", "12345678", "123456789", "1234567890", "12341234", "11111111",
            "00000000", "87654321", "123123123", "1q2w3e4r", "1qaz2wsx", "qwertyui", "qwerty123",
            "qwertyuiop", "asdfghjk", "asdfghjkl", "zxcvbnm1", "iloveyou", "iloveyou1",
            "sunshine", "princess", "football", "baseball", "superman", "starwars", "whatever",
            "trustno1", "letmein1", "welcome1", "welcome123", "admin123", "administrator",
            "abc12345", "abcd1234", "aa123456", "monkey123", "dragon123", "master123",
            "changeme", "computer", "internet", "secret123", "splitwise", "splitwise123");

    private PasswordPolicy() {}

    /** Throws {@link BadRequestException} with a message fit to show the user. */
    public static void validate(String password, String email) {
        if (password == null || password.length() < MIN_LENGTH) {
            throw new BadRequestException("Password must be at least " + MIN_LENGTH + " characters");
        }
        if (exceedsBcryptLimit(password)) {
            throw new BadRequestException("Password is too long. Use at most 72 characters"
                    + " (fewer if it contains emoji or non-Latin letters)");
        }
        String lower = password.toLowerCase(Locale.ROOT);
        if (COMMON.contains(lower)) {
            throw new BadRequestException("That password is too common. Choose something harder to guess");
        }
        if (email != null && !email.isBlank() && lower.equals(email.trim().toLowerCase(Locale.ROOT))) {
            throw new BadRequestException("Password can't be your email address");
        }
    }

    public static boolean exceedsBcryptLimit(String password) {
        return password != null && password.getBytes(StandardCharsets.UTF_8).length > MAX_BYTES;
    }
}
