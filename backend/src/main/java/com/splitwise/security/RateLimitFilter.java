package com.splitwise.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.lang.NonNull;
import org.springframework.security.web.util.matcher.IpAddressMatcher;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Pattern;

// Fixed-window rate limiter, in-memory and per-instance — enough to blunt naive brute-force
// / credential-stuffing against /api/auth/**, without pulling in Redis or a distributed
// limiter for what's currently a single-instance app. If this ever runs behind multiple
// instances, the window needs to move to a shared store (Redis) to stay effective.
@Component
public class RateLimitFilter extends OncePerRequestFilter {

    private static final String PROTECTED_PATH_PREFIX = "/api/auth/";
    private static final Pattern IPV4 = Pattern.compile("^\\d{1,3}(\\.\\d{1,3}){3}$");
    private static final Pattern IPV6 = Pattern.compile("^[0-9a-fA-F:.]+$");

    @Value("${app.rate-limit.auth.max-requests}")
    private int maxRequests;

    @Value("${app.rate-limit.auth.window-seconds}")
    private long windowSeconds;

    // Proxies whose X-Forwarded-For entries we believe. Empty (the default) means the header is
    // ignored entirely — otherwise any client could pick a fresh "IP" per request and never be
    // limited. Set this only to the address(es) of a reverse proxy / load balancer you control.
    private List<IpAddressMatcher> trustedProxies = List.of();

    private final ConcurrentHashMap<String, Window> windowsByClient = new ConcurrentHashMap<>();

    private static final class Window {
        volatile long windowStartEpochSeconds;
        final AtomicInteger count = new AtomicInteger(0);

        Window(long windowStartEpochSeconds) {
            this.windowStartEpochSeconds = windowStartEpochSeconds;
        }
    }

    // Comma-separated IPs or CIDR ranges (e.g. "10.0.0.0/8, 192.168.1.10"). Fails fast at startup
    // on a malformed entry rather than silently trusting nothing (or everything).
    @Value("${app.rate-limit.auth.trusted-proxies}")
    void setTrustedProxies(String csv) {
        List<IpAddressMatcher> matchers = new ArrayList<>();
        for (String raw : csv.split(",")) {
            String entry = raw.trim();
            if (entry.isEmpty()) continue;
            String address = entry.contains("/") ? entry.substring(0, entry.indexOf('/')) : entry;
            if (!isIpLiteral(address)) {
                throw new IllegalArgumentException("Invalid trusted proxy (expected an IP or CIDR range): " + entry);
            }
            matchers.add(new IpAddressMatcher(entry));
        }
        this.trustedProxies = List.copyOf(matchers);
    }

    @Override
    protected boolean shouldNotFilter(@NonNull HttpServletRequest request) {
        return !request.getRequestURI().startsWith(PROTECTED_PATH_PREFIX);
    }

    @Override
    protected void doFilterInternal(@NonNull HttpServletRequest request,
                                     @NonNull HttpServletResponse response,
                                     @NonNull FilterChain filterChain)
            throws ServletException, IOException {

        String clientKey = clientKey(request);
        long now = Instant.now().getEpochSecond();

        Window window = windowsByClient.computeIfAbsent(clientKey, k -> new Window(now));
        synchronized (window) {
            if (now - window.windowStartEpochSeconds >= windowSeconds) {
                window.windowStartEpochSeconds = now;
                window.count.set(0);
            }
            if (window.count.incrementAndGet() > maxRequests) {
                response.setStatus(429);
                response.setContentType("application/json");
                response.getWriter().write("{\"message\":\"Too many requests, try again shortly.\"}");
                return;
            }
        }

        opportunisticCleanup(now);
        filterChain.doFilter(request, response);
    }

    // Bounds memory from distinct clients over time without a scheduled job — cheap to check,
    // and only actually sweeps once the map has grown large enough to matter.
    private void opportunisticCleanup(long now) {
        if (windowsByClient.size() < 10_000) return;
        windowsByClient.entrySet().removeIf(e -> now - e.getValue().windowStartEpochSeconds >= windowSeconds * 2);
    }

    // Only a trusted proxy's word about the client is accepted. Walk X-Forwarded-For right to
    // left: each hop is appended by the proxy in front of it, so the first entry that isn't one
    // of our own proxies is the real client. Anything further left was supplied by that client
    // and is ignored — taking the leftmost entry would let them spoof it.
    //
    // Before that: our own Next.js /api proxy can vouch for the client with a shared secret.
    // Its IP isn't stable on hosted platforms, so a secret works where an IP allow-list can't.
    private String clientKey(HttpServletRequest request) {
        String vouched = clientIpFromOwnProxy(request);
        if (vouched != null) return vouched;

        String remoteAddr = request.getRemoteAddr();
        if (trustedProxies.isEmpty() || !isTrustedProxy(remoteAddr)) {
            return remoteAddr;
        }

        String forwardedFor = request.getHeader("X-Forwarded-For");
        if (forwardedFor == null || forwardedFor.isBlank()) {
            return remoteAddr;
        }

        String[] hops = forwardedFor.split(",");
        String client = remoteAddr;
        for (int i = hops.length - 1; i >= 0; i--) {
            String hop = hops[i].trim();
            if (hop.isEmpty()) continue;
            client = hop;
            if (!isTrustedProxy(hop)) break;
        }
        return client;
    }

    static final String PROXY_SECRET_HEADER = "X-Proxy-Secret";
    static final String CLIENT_IP_HEADER = "X-Client-IP";

    private byte[] proxySecret = new byte[0];

    @Value("${app.rate-limit.auth.proxy-secret:}")
    void setProxySecret(String secret) {
        String trimmed = secret == null ? "" : secret.trim();
        if (!trimmed.isEmpty() && trimmed.length() < 16) {
            throw new IllegalArgumentException("PROXY_SHARED_SECRET must be at least 16 characters");
        }
        this.proxySecret = trimmed.getBytes(StandardCharsets.UTF_8);
    }

    private String clientIpFromOwnProxy(HttpServletRequest request) {
        if (proxySecret.length == 0) return null;
        String presented = request.getHeader(PROXY_SECRET_HEADER);
        if (presented == null) return null;
        // Constant-time compare, so the secret can't be guessed byte by byte from timing.
        if (!MessageDigest.isEqual(proxySecret, presented.getBytes(StandardCharsets.UTF_8))) return null;
        String clientIp = request.getHeader(CLIENT_IP_HEADER);
        return clientIp != null && isIpLiteral(clientIp.trim()) ? clientIp.trim() : null;
    }

    private boolean isTrustedProxy(String address) {
        // Header values are client-controlled; never hand a non-IP string to the matcher, which
        // would otherwise reject it as a hostname (or, in older versions, try to resolve it).
        if (address == null || !isIpLiteral(address)) return false;
        return trustedProxies.stream().anyMatch(m -> m.matches(address));
    }

    private static boolean isIpLiteral(String s) {
        return IPV4.matcher(s).matches() || (s.indexOf(':') >= 0 && IPV6.matcher(s).matches());
    }
}
