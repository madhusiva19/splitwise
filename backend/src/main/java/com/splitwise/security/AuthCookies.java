package com.splitwise.security;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;

import java.time.Duration;

// The access and refresh tokens live only in httpOnly cookies, so no page script (and so no
// XSS payload) can read them. Each cookie is scoped as tightly as it can be:
// - access token: sent to every /api call; SameSite=Lax as a first CSRF layer (CSRF tokens in
//   SecurityConfig are the second).
// - refresh token: sent only to /api/auth (refresh + logout), and SameSite=Strict, so a
//   cross-site request can never trigger a refresh with it.
@Component
public class AuthCookies {

    public static final String ACCESS_COOKIE = "access_token";
    public static final String REFRESH_COOKIE = "refresh_token";

    private static final String ACCESS_PATH = "/api";
    private static final String REFRESH_PATH = "/api/auth";

    private final JwtUtil jwtUtil;
    private final boolean secure;

    public AuthCookies(JwtUtil jwtUtil, @Value("${app.auth.cookie-secure}") boolean secure) {
        this.jwtUtil = jwtUtil;
        this.secure = secure;
    }

    public boolean isSecure() {
        return secure;
    }

    public void setTokens(HttpServletResponse response, String accessToken, String refreshToken) {
        add(response, cookie(ACCESS_COOKIE, accessToken, ACCESS_PATH, "Lax",
                Duration.ofMillis(jwtUtil.getAccessTokenExpirationMs())));
        add(response, cookie(REFRESH_COOKIE, refreshToken, REFRESH_PATH, "Strict",
                Duration.ofMillis(jwtUtil.getRefreshTokenExpirationMs())));
    }

    // Path and SameSite must match the originals or the browser treats these as different
    // cookies and keeps the real ones.
    public void clearTokens(HttpServletResponse response) {
        add(response, cookie(ACCESS_COOKIE, "", ACCESS_PATH, "Lax", Duration.ZERO));
        add(response, cookie(REFRESH_COOKIE, "", REFRESH_PATH, "Strict", Duration.ZERO));
    }

    public String readAccessToken(HttpServletRequest request) {
        return read(request, ACCESS_COOKIE);
    }

    public String readRefreshToken(HttpServletRequest request) {
        return read(request, REFRESH_COOKIE);
    }

    private ResponseCookie cookie(String name, String value, String path, String sameSite, Duration maxAge) {
        return ResponseCookie.from(name, value)
                .httpOnly(true)
                .secure(secure)
                .sameSite(sameSite)
                .path(path)
                .maxAge(maxAge)
                .build();
    }

    private static void add(HttpServletResponse response, ResponseCookie cookie) {
        response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
    }

    private static String read(HttpServletRequest request, String name) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) return null;
        for (Cookie c : cookies) {
            if (name.equals(c.getName()) && c.getValue() != null && !c.getValue().isBlank()) {
                return c.getValue();
            }
        }
        return null;
    }
}
