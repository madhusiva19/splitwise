package com.splitwise.controller;

import com.splitwise.dto.AuthDtos.*;
import com.splitwise.exception.UnauthorizedException;
import com.splitwise.security.AuthCookies;
import com.splitwise.service.AuthService;
import com.splitwise.service.AuthService.IssuedSession;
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

    @PostMapping("/signup")
    public ResponseEntity<AuthResponse> signup(@Valid @RequestBody SignupRequest request, HttpServletResponse response) {
        return withCookies(authService.signup(request), response);
    }

    @PostMapping("/login")
    public ResponseEntity<AuthResponse> login(@Valid @RequestBody LoginRequest request, HttpServletResponse response) {
        return withCookies(authService.login(request), response);
    }

    @PostMapping("/refresh")
    public ResponseEntity<AuthResponse> refresh(HttpServletRequest request, HttpServletResponse response) {
        try {
            return withCookies(authService.refresh(authCookies.readRefreshToken(request)), response);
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
