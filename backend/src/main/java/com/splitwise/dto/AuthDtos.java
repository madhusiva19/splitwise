package com.splitwise.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public class AuthDtos {

    public record SignupRequest(
            @NotBlank String name,
            @Email @NotBlank String email,
            // Length is checked here as a first pass; PasswordPolicy has the full rules (72-byte
            // BCrypt limit, common passwords) and gives clearer messages.
            @NotBlank @Size(min = 8, max = 200, message = "Password must be at least 8 characters") String password
    ) {}

    public record LoginRequest(
            @Email @NotBlank String email,
            @NotBlank String password
    ) {}

    public record VerifyEmailRequest(
            @Email @NotBlank String email,
            @NotBlank @Size(max = 20) String code
    ) {}

    public record ResendCodeRequest(
            @Email @NotBlank String email
    ) {}

    public record ForgotPasswordRequest(
            @Email @NotBlank String email
    ) {}

    public record ResetPasswordRequest(
            @Email @NotBlank String email,
            @NotBlank @Size(max = 20) String code,
            @NotBlank @Size(min = 8, max = 200, message = "Password must be at least 8 characters") String newPassword
    ) {}

    public record ChangePasswordRequest(
            @NotBlank @Size(max = 200) String currentPassword,
            @NotBlank @Size(min = 8, max = 200, message = "Password must be at least 8 characters") String newPassword
    ) {}

    // Sign-up (and resend) answer: no session yet, the code has to be entered first.
    // emailSent is false when the mail server refused; the page then offers "Resend code".
    public record VerificationPendingResponse(
            String email,
            boolean emailSent,
            long resendAfterSeconds
    ) {}

    // Tokens never appear in a response body — they travel only as httpOnly cookies (see
    // AuthCookies) so page scripts can't read them. This is just who the session belongs to.
    public record AuthResponse(
            String userId,
            String name,
            String email
    ) {}
}
