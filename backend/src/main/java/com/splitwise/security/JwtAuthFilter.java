package com.splitwise.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.lang.NonNull;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import org.springframework.security.core.userdetails.UsernameNotFoundException;

@Component
@RequiredArgsConstructor
public class JwtAuthFilter extends OncePerRequestFilter {

    private final JwtUtil jwtUtil;
    private final AppUserDetailsService userDetailsService;
    private final AuthCookies authCookies;

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return request.getServletPath().startsWith("/api/auth/");
    }

    @Override
    protected void doFilterInternal(@NonNull HttpServletRequest request,
                                     @NonNull HttpServletResponse response,
                                     @NonNull FilterChain filterChain)
            throws ServletException, IOException {

        // The access token arrives only as the httpOnly access_token cookie. There is no
        // Authorization: Bearer path any more — tokens are never handed to page scripts, so
        // nothing legitimate could send one, and a single auth path keeps CSRF rules uniform.
        String token = authCookies.readAccessToken(request);

        if (token == null) {
            filterChain.doFilter(request, response);
            return;
        }

        if (jwtUtil.isTokenValid(token) && "ACCESS".equals(jwtUtil.extractTokenType(token))) {
            String userId = jwtUtil.extractUserId(token);

            if (SecurityContextHolder.getContext().getAuthentication() == null) {
                // We look up by id here via a lightweight approach: userDetailsService
                // is keyed by email in this scaffold, so in AuthController/service layer
                // consider adding a loadUserById variant if you index lookups by id often.
                UserDetails userDetails;
                try {
                    userDetails = userDetailsService.loadUserById(userId);
                } catch (UsernameNotFoundException e) {
                    // Token for an account that no longer exists: treat as not logged in.
                    filterChain.doFilter(request, response);
                    return;
                }

                if (issuedBeforeSessionsRevoked(token, userDetails)) {
                    // "Log out of all devices" happened after this token was issued.
                    filterChain.doFilter(request, response);
                    return;
                }

                UsernamePasswordAuthenticationToken authToken =
                        new UsernamePasswordAuthenticationToken(userDetails, null, userDetails.getAuthorities());
                authToken.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));

                SecurityContextHolder.getContext().setAuthentication(authToken);
            }
        }

        filterChain.doFilter(request, response);
    }

    // JWT issue times have whole-second precision, so the revocation time is truncated the
    // same way: a token from the same second as the revocation still counts as "after" (that
    // is the fresh login right after it), anything earlier is refused.
    private boolean issuedBeforeSessionsRevoked(String token, UserDetails userDetails) {
        if (!(userDetails instanceof AppUserDetails app)) return false;
        Instant revokedAt = app.getUser().getSessionsRevokedAt();
        if (revokedAt == null) return false;
        Instant issuedAt = jwtUtil.extractIssuedAt(token);
        return issuedAt == null || issuedAt.isBefore(revokedAt.truncatedTo(ChronoUnit.SECONDS));
    }
}
