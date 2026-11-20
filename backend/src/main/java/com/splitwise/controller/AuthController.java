package com.splitwise.controller;

import com.splitwise.dto.AuthDtos.*;
import com.splitwise.exception.RefreshRaceException;
import com.splitwise.exception.TooManyRequestsException;
import com.splitwise.exception.UnauthorizedException;
import com.splitwise.security.AuthCookies;
import com.splitwise.service.AuthService;
import com.splitwise.service.AuthService.IssuedSession;
import com.splitwise.service.AuthService.PendingVerification;
import com.splitwise.service.EmailVerificationService;
import com.splitwise.mail.VerificationMailer;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

// Tokens go out as httpOnly cookies (AuthCookies) and come back the same way; response bodies
// only say who is logged in. /api/auth/** is exempt from CSRF checks — see SecurityConfig.
@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthController {

    private final AuthService authService;
    private final AuthCookies authCookies;
    private final VerificationMailer verificationMailer;
    private final EmailVerificationService emailVerification;

    // 202: the account exists but isn't usable until the emailed code is entered.
    @PostMapping("/signup")
    public ResponseEntity<VerificationPendingResponse> signup(@Valid @RequestBody SignupRequest request) {
        PendingVerification pending = authService.signup(request); // committed here
        boolean sent = verificationMailer.send(pending);
        return ResponseEntity.accepted().body(new VerificationPendingResponse(
                pending.email(), sent, emailVerification.resendCooldownSeconds()));
    }

    // Right code: the email is verified and the user is signed in (cookies set).
    @PostMapping("/verify-email")
    public ResponseEntity<AuthResponse> verifyEmail(@Valid @RequestBody VerifyEmailRequest request,
                                                    HttpServletResponse response) {
        return withCookies(authService.verifyEmail(request), response);
    }

    // Same 202 whether or not a sign-up is waiting for this email, so it can't be used to
    // check who has an account.
    @PostMapping("/resend-code")
    public ResponseEntity<VerificationPendingResponse> resendCode(@Valid @RequestBody ResendCodeRequest request) {
        boolean sent = authService.resendCode(request.email())
                .map(verificationMailer::send)
                .orElse(true);
        return ResponseEntity.accepted().body(new VerificationPendingResponse(
                request.email().trim().toLowerCase(java.util.Locale.ROOT), sent,
                emailVerification.resendCooldownSeconds()));
    }

    // Same 202 whether or not the email has an account (and even when a code was sent too
    // recently), so this can't be used to check who has an account. The page enforces the
    // resend countdown itself.
    @PostMapping("/forgot-password")
    public ResponseEntity<VerificationPendingResponse> forgotPassword(@Valid @RequestBody ForgotPasswordRequest request) {
        boolean sent = true;
        try {
            sent = authService.requestPasswordReset(request.email())
                    .map(verificationMailer::sendPasswordReset)
                    .orElse(true);
        } catch (TooManyRequestsException e) {
            // Nothing new is sent; the code from the earlier email still works.
        }
        return ResponseEntity.accepted().body(new VerificationPendingResponse(
                request.email().trim().toLowerCase(java.util.Locale.ROOT), sent,
                emailVerification.resendCooldownSeconds()));
    }

    // Right code: new password set, every session ended (this browser's cookies too). The user
    // then logs in with the new password.
    @PostMapping("/reset-password")
    public ResponseEntity<Void> resetPassword(@Valid @RequestBody ResetPasswordRequest request,
                                              HttpServletResponse response) {
        AuthService.PasswordChanged changed = authService.resetPassword(request); // committed here
        authCookies.clearTokens(response);
        verificationMailer.sendPasswordChanged(changed.email(), changed.name());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/login")
    public ResponseEntity<AuthResponse> login(@Valid @RequestBody LoginRequest request, HttpServletResponse response) {
        return withCookies(authService.login(request), response);
    }

    @PostMapping("/refresh")
    public ResponseEntity<AuthResponse> refresh(HttpServletRequest request, HttpServletResponse response) {
        try {
            return withCookies(authService.refresh(authCookies.readRefreshToken(request)), response);
        } catch (RefreshRaceException e) {
            // Another tab rotated this token a moment ago and its response already set newer
            // cookies; clearing here would log the user out. The caller just retries.
            throw e;
        } catch (UnauthorizedException e) {
            // A dead refresh token is useless; drop both cookies so the browser's state matches.
            authCookies.clearTokens(response);
            throw e;
        }
    }

    @PostMapping("/logout")
    public ResponseEntity<Void> logout(HttpServletRequest request, HttpServletResponse response) {
        authService.logout(authCookies.readRefreshToken(request));
        authCookies.clearTokens(response);
        return ResponseEntity.noContent().build();
    }

    private ResponseEntity<AuthResponse> withCookies(IssuedSession session, HttpServletResponse response) {
        authCookies.setTokens(response, session.accessToken(), session.refreshToken());
        return ResponseEntity.ok(session.user());
    }
}
