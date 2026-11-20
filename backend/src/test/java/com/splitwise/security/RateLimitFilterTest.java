package com.splitwise.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.PrintWriter;
import java.io.StringWriter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RateLimitFilterTest {

    @Mock private HttpServletRequest request;
    @Mock private HttpServletResponse response;
    @Mock private FilterChain filterChain;

    private RateLimitFilter filter;

    @BeforeEach
    void setUp() {
        filter = new RateLimitFilter();
        ReflectionTestUtils.setField(filter, "maxRequests", 2);
        ReflectionTestUtils.setField(filter, "windowSeconds", 60L);
    }

    @Test
    void shouldNotFilter_onlyAppliesToAuthPaths() {
        when(request.getRequestURI()).thenReturn("/api/groups");
        assertThat(filter.shouldNotFilter(request)).isTrue();

        when(request.getRequestURI()).thenReturn("/api/auth/login");
        assertThat(filter.shouldNotFilter(request)).isFalse();
    }

    @Test
    void allowsRequestsUnderTheLimitThenBlocksOnceExceeded() throws Exception {
        when(request.getRemoteAddr()).thenReturn("10.0.0.5");
        StringWriter body = new StringWriter();
        when(response.getWriter()).thenReturn(new PrintWriter(body));

        // maxRequests = 2: first two calls pass through, third is blocked.
        filter.doFilterInternal(request, response, filterChain);
        filter.doFilterInternal(request, response, filterChain);
        verify(filterChain, times(2)).doFilter(request, response);

        filter.doFilterInternal(request, response, filterChain);
        verify(filterChain, times(2)).doFilter(request, response); // still 2 — third was blocked
        verify(response).setStatus(429);
    }

    @Test
    void tracksDifferentClientsIndependently() throws Exception {
        when(request.getRemoteAddr()).thenReturn("10.0.0.1");
        filter.doFilterInternal(request, response, filterChain);
        filter.doFilterInternal(request, response, filterChain);

        when(request.getRemoteAddr()).thenReturn("10.0.0.2");
        filter.doFilterInternal(request, response, filterChain);

        // 2 for the first client + 1 for the second = 3 total passes, none blocked yet.
        verify(filterChain, times(3)).doFilter(request, response);
        verify(response, org.mockito.Mockito.never()).setStatus(429);
    }

    // ---- X-Forwarded-For handling ----

    @Test
    void ignoresXForwardedForWhenNoTrustedProxiesConfigured() throws Exception {
        // A direct client rotating the header on every request must still be limited by its
        // real connection address. lenient(): the header should never even be read here.
        when(request.getRemoteAddr()).thenReturn("198.51.100.9");
        lenient().when(request.getHeader("X-Forwarded-For")).thenReturn("1.1.1.1", "2.2.2.2", "3.3.3.3");
        when(response.getWriter()).thenReturn(new PrintWriter(new StringWriter()));

        filter.doFilterInternal(request, response, filterChain);
        filter.doFilterInternal(request, response, filterChain);
        filter.doFilterInternal(request, response, filterChain);

        verify(filterChain, times(2)).doFilter(request, response);
        verify(response).setStatus(429);
        verify(request, never()).getHeader("X-Forwarded-For");
    }

    @Test
    void ignoresXForwardedForFromUntrustedPeer() throws Exception {
        filter.setTrustedProxies("10.0.0.1");
        when(request.getRemoteAddr()).thenReturn("198.51.100.9"); // not the proxy
        lenient().when(request.getHeader("X-Forwarded-For")).thenReturn("1.1.1.1", "2.2.2.2", "3.3.3.3");
        when(response.getWriter()).thenReturn(new PrintWriter(new StringWriter()));

        filter.doFilterInternal(request, response, filterChain);
        filter.doFilterInternal(request, response, filterChain);
        filter.doFilterInternal(request, response, filterChain);

        verify(filterChain, times(2)).doFilter(request, response);
        verify(response).setStatus(429);
    }

    @Test
    void behindTrustedProxy_keysByForwardedClient() throws Exception {
        filter.setTrustedProxies("10.0.0.1");
        when(request.getRemoteAddr()).thenReturn("10.0.0.1");
        when(request.getHeader("X-Forwarded-For")).thenReturn("203.0.113.7", "203.0.113.7", "203.0.113.8");

        filter.doFilterInternal(request, response, filterChain);
        filter.doFilterInternal(request, response, filterChain);
        filter.doFilterInternal(request, response, filterChain);

        // Two calls from .7 and one from .8 — distinct clients behind the same proxy, none blocked.
        verify(filterChain, times(3)).doFilter(request, response);
        verify(response, never()).setStatus(429);
    }

    @Test
    void behindTrustedProxy_spoofedLeftmostEntriesAreIgnored() throws Exception {
        // The client prepends a different fake IP each time; the proxy appends the real one.
        filter.setTrustedProxies("10.0.0.1");
        when(request.getRemoteAddr()).thenReturn("10.0.0.1");
        when(request.getHeader("X-Forwarded-For"))
                .thenReturn("1.1.1.1, 203.0.113.7", "2.2.2.2, 203.0.113.7", "3.3.3.3, 203.0.113.7");
        when(response.getWriter()).thenReturn(new PrintWriter(new StringWriter()));

        filter.doFilterInternal(request, response, filterChain);
        filter.doFilterInternal(request, response, filterChain);
        filter.doFilterInternal(request, response, filterChain);

        verify(filterChain, times(2)).doFilter(request, response);
        verify(response).setStatus(429);
    }

    @Test
    void behindTrustedProxyChain_skipsTrustedHopsMatchedByCidr() throws Exception {
        // client -> CDN edge (10.1.2.3) -> load balancer (10.0.0.1) -> app
        filter.setTrustedProxies("10.0.0.0/8");
        when(request.getRemoteAddr()).thenReturn("10.0.0.1");
        when(request.getHeader("X-Forwarded-For"))
                .thenReturn("203.0.113.7, 10.1.2.3", "9.9.9.9, 203.0.113.7, 10.1.2.3", "203.0.113.7, 10.1.2.3");
        when(response.getWriter()).thenReturn(new PrintWriter(new StringWriter()));

        filter.doFilterInternal(request, response, filterChain);
        filter.doFilterInternal(request, response, filterChain);
        filter.doFilterInternal(request, response, filterChain);

        // All three resolve to 203.0.113.7 (the spoofed 9.9.9.9 is left of it) -> third blocked.
        verify(filterChain, times(2)).doFilter(request, response);
        verify(response).setStatus(429);
    }

    @Test
    void behindTrustedProxy_nonIpHopIsUsedAsKeyWithoutBeingTrusted() throws Exception {
        filter.setTrustedProxies("10.0.0.1");
        when(request.getRemoteAddr()).thenReturn("10.0.0.1");
        when(request.getHeader("X-Forwarded-For")).thenReturn("unknown", "unknown", "unknown");
        when(response.getWriter()).thenReturn(new PrintWriter(new StringWriter()));

        filter.doFilterInternal(request, response, filterChain);
        filter.doFilterInternal(request, response, filterChain);
        filter.doFilterInternal(request, response, filterChain);

        verify(filterChain, times(2)).doFilter(request, response);
        verify(response).setStatus(429);
    }

    @Test
    void behindTrustedProxy_missingHeaderFallsBackToRemoteAddr() throws Exception {
        filter.setTrustedProxies("10.0.0.1");
        when(request.getRemoteAddr()).thenReturn("10.0.0.1");
        when(response.getWriter()).thenReturn(new PrintWriter(new StringWriter()));

        filter.doFilterInternal(request, response, filterChain);
        filter.doFilterInternal(request, response, filterChain);
        filter.doFilterInternal(request, response, filterChain);

        verify(filterChain, times(2)).doFilter(request, response);
        verify(response).setStatus(429);
    }

    @Test
    void setTrustedProxies_acceptsBlankAndIpv6AndRejectsHostnames() {
        filter.setTrustedProxies("");
        filter.setTrustedProxies(" 10.0.0.1 , 192.168.0.0/16, ::1 ");

        assertThatThrownBy(() -> filter.setTrustedProxies("proxy.example.com"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("proxy.example.com");
    }

    // ---- client IP vouched for by our own Next.js proxy (shared secret) ----

    private static final String SECRET = "0123456789abcdef-proxy";

    private static org.springframework.mock.web.MockHttpServletRequest proxied(String secret, String clientIp) {
        var req = new org.springframework.mock.web.MockHttpServletRequest("POST", "/api/auth/login");
        req.setRemoteAddr("10.10.10.10"); // the Next server, same for every visitor
        if (secret != null) req.addHeader(RateLimitFilter.PROXY_SECRET_HEADER, secret);
        if (clientIp != null) req.addHeader(RateLimitFilter.CLIENT_IP_HEADER, clientIp);
        return req;
    }

    private int passedThrough(String secret, String... clientIps) throws Exception {
        int passed = 0;
        for (String ip : clientIps) {
            var res = new org.springframework.mock.web.MockHttpServletResponse();
            var chain = new org.springframework.mock.web.MockFilterChain();
            filter.doFilterInternal(proxied(secret, ip), res, chain);
            if (chain.getRequest() != null) passed++;
        }
        return passed;
    }

    @Test
    void withProxySecret_eachVisitorGetsTheirOwnBucket() throws Exception {
        filter.setProxySecret(SECRET);
        // maxRequests = 2 per client: three visitors x two requests all pass.
        assertThat(passedThrough(SECRET, "1.1.1.1", "1.1.1.1", "2.2.2.2", "2.2.2.2", "3.3.3.3", "3.3.3.3")).isEqualTo(6);
        // ...and a third request from one of them is blocked.
        assertThat(passedThrough(SECRET, "1.1.1.1")).isZero();
    }

    @Test
    void wrongOrMissingSecret_ignoresTheClientIpHeader() throws Exception {
        filter.setProxySecret(SECRET);
        // Spoofed X-Client-IP values without the right secret all share the connection's bucket.
        assertThat(passedThrough("wrong-secret-value-123", "1.1.1.1", "2.2.2.2", "3.3.3.3")).isEqualTo(2);
        assertThat(passedThrough(null, "4.4.4.4")).isZero();
    }

    @Test
    void noSecretConfigured_ignoresTheHeadersEntirely() throws Exception {
        filter.setProxySecret("");
        assertThat(passedThrough(SECRET, "1.1.1.1", "2.2.2.2", "3.3.3.3")).isEqualTo(2);
    }

    @Test
    void nonIpClientHeaderIsIgnored() throws Exception {
        filter.setProxySecret(SECRET);
        assertThat(passedThrough(SECRET, "not-an-ip", "also-not", "nope")).isEqualTo(2);
    }

    @Test
    void shortProxySecretIsRejectedAtStartup() {
        assertThatThrownBy(() -> filter.setProxySecret("short"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("PROXY_SHARED_SECRET");
    }
}
