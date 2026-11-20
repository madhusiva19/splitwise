package com.splitwise.security;

import com.splitwise.config.SecurityConfig;
import com.splitwise.controller.AuthController;
import com.splitwise.controller.GroupController;
import com.splitwise.controller.UserController;
import com.splitwise.dto.AuthDtos.AuthResponse;
import com.splitwise.entity.User;
import com.splitwise.exception.UnauthorizedException;
import com.splitwise.service.AuthService;
import com.splitwise.service.AuthService.IssuedSession;
import com.splitwise.service.GroupService;
import com.splitwise.service.UserService;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// Web-layer slice: real SecurityConfig, JwtAuthFilter, RateLimitFilter and AuthCookies, with
// services and JwtUtil mocked. No database, no full application context. Covers how tokens
// travel (httpOnly cookies only) and the CSRF rules for cookie-authenticated requests.
@WebMvcTest(controllers = {AuthController.class, UserController.class, GroupController.class})
@Import({SecurityConfig.class, AuthCookies.class})
@TestPropertySource(properties = {
        "app.cors.allowed-origins=http://localhost:3000",
        "app.rate-limit.auth.max-requests=1000",
        "app.rate-limit.auth.window-seconds=60",
        "app.rate-limit.auth.trusted-proxies=",
        "app.auth.cookie-secure=true",
})
class CookieAuthWebTest {

    @Autowired private MockMvc mockMvc;

    @MockBean private AuthService authService;
    @MockBean private UserService userService;
    @MockBean private GroupService groupService;
    @MockBean private com.splitwise.service.GroupSummaryService groupSummaryService;
    @MockBean private com.splitwise.mail.VerificationMailer verificationMailer;
    @MockBean private com.splitwise.service.EmailVerificationService emailVerificationService;
    @MockBean private JwtUtil jwtUtil;
    @MockBean private AppUserDetailsService userDetailsService;

    private static final String LOGIN_JSON = "{\"email\":\"madhu@example.com\",\"password\":\"password123\"}";
    private static final IssuedSession SESSION =
            new IssuedSession("access-jwt", "refresh-jwt", new AuthResponse("u1", "Madhu", "madhu@example.com"));

    @BeforeEach
    void setUp() {
        when(jwtUtil.getAccessTokenExpirationMs()).thenReturn(900_000L);
        when(jwtUtil.getRefreshTokenExpirationMs()).thenReturn(604_800_000L);

        // "good-access" is the only access token the mocked JwtUtil accepts.
        when(jwtUtil.isTokenValid("good-access")).thenReturn(true);
        when(jwtUtil.extractTokenType("good-access")).thenReturn("ACCESS");
        when(jwtUtil.extractUserId("good-access")).thenReturn("u1");
        User user = User.builder().id("u1").name("Madhu").email("madhu@example.com").passwordHash("x").build();
        when(userDetailsService.loadUserById("u1")).thenReturn(new AppUserDetails(user));
    }

    private static Cookie accessCookie() {
        return new Cookie(AuthCookies.ACCESS_COOKIE, "good-access");
    }

    private static String setCookie(MockHttpServletResponse response, String name) {
        List<String> matches = response.getHeaders("Set-Cookie").stream()
                .filter(h -> h.startsWith(name + "="))
                .toList();
        assertThat(matches).as("Set-Cookie for %s", name).hasSize(1);
        return matches.get(0);
    }

    // ---- login / signup / refresh / logout ----

    @Test
    void login_setsHttpOnlyTokenCookies_andReturnsNoTokensInBody() throws Exception {
        when(authService.login(any())).thenReturn(SESSION);

        // No CSRF token sent: /api/auth/** is exempt.
        MockHttpServletResponse response = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON).content(LOGIN_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userId").value("u1"))
                .andExpect(jsonPath("$.name").value("Madhu"))
                .andExpect(jsonPath("$.accessToken").doesNotExist())
                .andExpect(jsonPath("$.refreshToken").doesNotExist())
                .andReturn().getResponse();

        assertThat(setCookie(response, AuthCookies.ACCESS_COOKIE))
                .startsWith("access_token=access-jwt;")
                .contains("Path=/api;", "Max-Age=900;", "HttpOnly", "Secure", "SameSite=Lax");
        assertThat(setCookie(response, AuthCookies.REFRESH_COOKIE))
                .startsWith("refresh_token=refresh-jwt;")
                .contains("Path=/api/auth;", "Max-Age=604800;", "HttpOnly", "Secure", "SameSite=Strict");
    }

    // ---- sign-up with an emailed code ----

    private static final String SIGNUP_JSON =
            "{\"name\":\"Madhu\",\"email\":\"madhu@example.com\",\"password\":\"a long phrase\"}";

    @Test
    void signup_returns202_emailsTheCode_andSetsNoSessionCookies() throws Exception {
        when(authService.signup(any())).thenReturn(
                new com.splitwise.service.AuthService.PendingVerification("madhu@example.com", "Madhu", "123456"));
        when(verificationMailer.send(any())).thenReturn(true);
        when(emailVerificationService.resendCooldownSeconds()).thenReturn(60L);

        MockHttpServletResponse response = mockMvc.perform(post("/api/auth/signup")
                        .contentType(MediaType.APPLICATION_JSON).content(SIGNUP_JSON))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.email").value("madhu@example.com"))
                .andExpect(jsonPath("$.emailSent").value(true))
                .andExpect(jsonPath("$.resendAfterSeconds").value(60))
                .andExpect(jsonPath("$.code").doesNotExist())
                .andReturn().getResponse();

        verify(verificationMailer).send(any());
        assertThat(response.getHeaders("Set-Cookie"))
                .noneMatch(c -> c.startsWith("access_token=") || c.startsWith("refresh_token="));
    }

    @Test
    void signup_whenTheEmailCantBeSent_stillReturns202_withEmailSentFalse() throws Exception {
        when(authService.signup(any())).thenReturn(
                new com.splitwise.service.AuthService.PendingVerification("madhu@example.com", "Madhu", "123456"));
        when(verificationMailer.send(any())).thenReturn(false);

        mockMvc.perform(post("/api/auth/signup").contentType(MediaType.APPLICATION_JSON).content(SIGNUP_JSON))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.emailSent").value(false));
    }

    @Test
    void verifyEmail_withTheRightCode_setsSessionCookies() throws Exception {
        when(authService.verifyEmail(any())).thenReturn(SESSION);

        MockHttpServletResponse response = mockMvc.perform(post("/api/auth/verify-email")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"madhu@example.com\",\"code\":\"123456\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userId").value("u1"))
                .andReturn().getResponse();

        assertThat(setCookie(response, AuthCookies.ACCESS_COOKIE)).startsWith("access_token=access-jwt;");
    }

    @Test
    void resendCode_answersTheSameForUnknownEmails() throws Exception {
        when(authService.resendCode("nobody@example.com")).thenReturn(java.util.Optional.empty());

        mockMvc.perform(post("/api/auth/resend-code").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"nobody@example.com\"}"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.emailSent").value(true));
        verify(verificationMailer, never()).send(any());
    }

    @Test
    void forgotPassword_emailsAResetCode() throws Exception {
        when(authService.requestPasswordReset("madhu@example.com")).thenReturn(java.util.Optional.of(
                new com.splitwise.service.AuthService.PendingVerification("madhu@example.com", "Madhu", "654321")));
        when(verificationMailer.sendPasswordReset(any())).thenReturn(true);

        mockMvc.perform(post("/api/auth/forgot-password").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"madhu@example.com\"}"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.emailSent").value(true))
                .andExpect(jsonPath("$.code").doesNotExist());
        verify(verificationMailer).sendPasswordReset(any());
    }

    @Test
    void forgotPassword_answersTheSameForUnknownEmails_andWhenRateLimited() throws Exception {
        when(authService.requestPasswordReset("nobody@example.com")).thenReturn(java.util.Optional.empty());
        when(authService.requestPasswordReset("madhu@example.com"))
                .thenThrow(new com.splitwise.exception.TooManyRequestsException("Please wait"));

        for (String email : new String[]{"nobody@example.com", "madhu@example.com"}) {
            mockMvc.perform(post("/api/auth/forgot-password").contentType(MediaType.APPLICATION_JSON)
                            .content("{\"email\":\"" + email + "\"}"))
                    .andExpect(status().isAccepted())
                    .andExpect(jsonPath("$.emailSent").value(true));
        }
        verify(verificationMailer, never()).sendPasswordReset(any());
    }

    @Test
    void resetPassword_clearsThisBrowsersCookies_andSendsTheChangedNotice() throws Exception {
        when(authService.resetPassword(any()))
                .thenReturn(new com.splitwise.service.AuthService.PasswordChanged("madhu@example.com", "Madhu"));

        MockHttpServletResponse response = mockMvc.perform(post("/api/auth/reset-password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"madhu@example.com\",\"code\":\"654321\",\"newPassword\":\"a new long phrase\"}"))
                .andExpect(status().isNoContent())
                .andReturn().getResponse();

        verify(verificationMailer).sendPasswordChanged("madhu@example.com", "Madhu");
        assertThat(setCookie(response, AuthCookies.ACCESS_COOKIE)).startsWith("access_token=;").contains("Max-Age=0");
        assertThat(setCookie(response, AuthCookies.REFRESH_COOKIE)).startsWith("refresh_token=;").contains("Max-Age=0");
    }

    @Test
    void resetPassword_withAWrongCode_is400_andSendsNothing() throws Exception {
        when(authService.resetPassword(any()))
                .thenThrow(new com.splitwise.exception.BadRequestException("That code isn't right. 4 tries left."));

        mockMvc.perform(post("/api/auth/reset-password").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"madhu@example.com\",\"code\":\"000000\",\"newPassword\":\"a new long phrase\"}"))
                .andExpect(status().isBadRequest());
        verify(verificationMailer, never()).sendPasswordChanged(any(), any());
    }

    @Test
    void login_forAnUnverifiedAccount_is403_withAMachineReadableCode() throws Exception {
        when(authService.login(any())).thenThrow(new com.splitwise.exception.EmailNotVerifiedException());

        mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content(LOGIN_JSON))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("EMAIL_NOT_VERIFIED"));
    }

    @Test
    void anyResponse_issuesAReadableCsrfCookie() throws Exception {
        when(authService.login(any())).thenReturn(SESSION);

        MockHttpServletResponse response = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON).content(LOGIN_JSON))
                .andReturn().getResponse();

        Cookie xsrf = response.getCookie("XSRF-TOKEN");
        assertThat(xsrf).isNotNull();
        assertThat(xsrf.getValue()).isNotBlank();
        assertThat(xsrf.isHttpOnly()).as("the page must be able to read it").isFalse();
        assertThat(xsrf.getPath()).isEqualTo("/");
    }

    @Test
    void refresh_readsTheRefreshCookie_andSetsRotatedCookies() throws Exception {
        when(authService.refresh("old-refresh")).thenReturn(SESSION);

        MockHttpServletResponse response = mockMvc.perform(post("/api/auth/refresh")
                        .cookie(new Cookie(AuthCookies.REFRESH_COOKIE, "old-refresh")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userId").value("u1"))
                .andReturn().getResponse();

        verify(authService).refresh("old-refresh");
        assertThat(setCookie(response, AuthCookies.ACCESS_COOKIE)).startsWith("access_token=access-jwt;");
        assertThat(setCookie(response, AuthCookies.REFRESH_COOKIE)).startsWith("refresh_token=refresh-jwt;");
    }

    @Test
    void refresh_failure_returns401_andClearsBothCookies() throws Exception {
        when(authService.refresh(null)).thenThrow(new UnauthorizedException("No refresh token — please log in again"));

        MockHttpServletResponse response = mockMvc.perform(post("/api/auth/refresh"))
                .andExpect(status().isUnauthorized())
                .andReturn().getResponse();

        assertThat(setCookie(response, AuthCookies.ACCESS_COOKIE)).contains("Max-Age=0", "Path=/api;");
        assertThat(setCookie(response, AuthCookies.REFRESH_COOKIE)).contains("Max-Age=0", "Path=/api/auth;");
    }

    @Test
    void refresh_raceWithAnotherTab_returns401_butKeepsTheCookies() throws Exception {
        when(authService.refresh("just-rotated"))
                .thenThrow(new com.splitwise.exception.RefreshRaceException("Refresh token was just rotated"));

        MockHttpServletResponse response = mockMvc.perform(post("/api/auth/refresh")
                        .cookie(new Cookie(AuthCookies.REFRESH_COOKIE, "just-rotated")))
                .andExpect(status().isUnauthorized())
                .andReturn().getResponse();

        assertThat(response.getHeaders("Set-Cookie"))
                .noneMatch(c -> c.startsWith(AuthCookies.ACCESS_COOKIE + "=") || c.startsWith(AuthCookies.REFRESH_COOKIE + "="));
    }

    @Test
    void logout_revokesTheRefreshToken_andClearsBothCookies() throws Exception {
        MockHttpServletResponse response = mockMvc.perform(post("/api/auth/logout")
                        .cookie(new Cookie(AuthCookies.REFRESH_COOKIE, "refresh-jwt")))
                .andExpect(status().isNoContent())
                .andReturn().getResponse();

        verify(authService).logout("refresh-jwt");
        assertThat(setCookie(response, AuthCookies.ACCESS_COOKIE)).startsWith("access_token=;").contains("Max-Age=0");
        assertThat(setCookie(response, AuthCookies.REFRESH_COOKIE)).startsWith("refresh_token=;").contains("Max-Age=0");
    }

    // ---- authenticating requests ----

    @Test
    void me_withAccessCookie_returnsTheCurrentUser() throws Exception {
        mockMvc.perform(get("/api/users/me").cookie(accessCookie()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userId").value("u1"))
                .andExpect(jsonPath("$.email").value("madhu@example.com"));
    }

    @Test
    void me_withoutCookie_is401() throws Exception {
        mockMvc.perform(get("/api/users/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("Authentication required"));
    }

    @Test
    void bearerHeader_isNoLongerAccepted() throws Exception {
        mockMvc.perform(get("/api/users/me").header("Authorization", "Bearer good-access"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void refreshTokenInTheAccessCookie_isRejected() throws Exception {
        when(jwtUtil.isTokenValid("a-refresh-jwt")).thenReturn(true);
        when(jwtUtil.extractTokenType("a-refresh-jwt")).thenReturn("REFRESH");

        mockMvc.perform(get("/api/users/me").cookie(new Cookie(AuthCookies.ACCESS_COOKIE, "a-refresh-jwt")))
                .andExpect(status().isUnauthorized());
    }

    // ---- CSRF on state-changing requests ----

    @Test
    void post_withoutCsrfToken_is403_andNeverReachesTheController() throws Exception {
        mockMvc.perform(post("/api/groups").cookie(accessCookie())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Trip\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("CSRF")));

        verify(groupService, never()).createGroup(anyString(), any());
    }

    @Test
    void post_withMismatchedCsrfToken_is403() throws Exception {
        mockMvc.perform(post("/api/groups")
                        .cookie(accessCookie(), new Cookie("XSRF-TOKEN", "the-real-one"))
                        .header("X-XSRF-TOKEN", "a-guess")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Trip\"}"))
                .andExpect(status().isForbidden());

        verify(groupService, never()).createGroup(anyString(), any());
    }

    @Test
    void post_withMatchingCsrfCookieAndHeader_reachesTheController() throws Exception {
        mockMvc.perform(post("/api/groups")
                        .cookie(accessCookie(), new Cookie("XSRF-TOKEN", "csrf-123"))
                        .header("X-XSRF-TOKEN", "csrf-123")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Trip\"}"))
                .andExpect(status().isOk());

        verify(groupService).createGroup(eq("u1"), any());
    }

    @Test
    void get_doesNotNeedACsrfToken() throws Exception {
        mockMvc.perform(get("/api/groups").cookie(accessCookie()))
                .andExpect(status().isOk());
    }

    // ---- log out of all devices ----

    @Test
    void logoutAll_revokesEverything_andClearsThisDevicesCookies() throws Exception {
        MockHttpServletResponse response = mockMvc.perform(post("/api/users/me/logout-all")
                        .cookie(accessCookie(), new Cookie("XSRF-TOKEN", "csrf-123"))
                        .header("X-XSRF-TOKEN", "csrf-123"))
                .andExpect(status().isNoContent())
                .andReturn().getResponse();

        verify(authService).logoutEverywhere("u1");
        assertThat(setCookie(response, AuthCookies.ACCESS_COOKIE)).contains("Max-Age=0");
        assertThat(setCookie(response, AuthCookies.REFRESH_COOKIE)).contains("Max-Age=0");
    }

    private static final String CHANGE_PASSWORD_JSON =
            "{\"currentPassword\":\"old long phrase\",\"newPassword\":\"new long phrase\"}";

    @Test
    void changePassword_setsFreshCookiesForThisDevice_andSendsTheNotice() throws Exception {
        when(authService.changePassword(eq("u1"), any())).thenReturn(new com.splitwise.service.AuthService.ChangedPassword(
                SESSION, new com.splitwise.service.AuthService.PasswordChanged("madhu@example.com", "Madhu")));

        MockHttpServletResponse response = mockMvc.perform(post("/api/users/me/password")
                        .cookie(accessCookie(), new Cookie("XSRF-TOKEN", "csrf-123"))
                        .header("X-XSRF-TOKEN", "csrf-123")
                        .contentType(MediaType.APPLICATION_JSON).content(CHANGE_PASSWORD_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userId").value("u1"))
                .andReturn().getResponse();

        assertThat(setCookie(response, AuthCookies.ACCESS_COOKIE)).startsWith("access_token=access-jwt;");
        assertThat(setCookie(response, AuthCookies.REFRESH_COOKIE)).startsWith("refresh_token=refresh-jwt;");
        verify(verificationMailer).sendPasswordChanged("madhu@example.com", "Madhu");
    }

    @Test
    void changePassword_needsACsrfToken_andALogin() throws Exception {
        mockMvc.perform(post("/api/users/me/password").cookie(accessCookie())
                        .contentType(MediaType.APPLICATION_JSON).content(CHANGE_PASSWORD_JSON))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/users/me/password")
                        .cookie(new Cookie("XSRF-TOKEN", "csrf-123")).header("X-XSRF-TOKEN", "csrf-123")
                        .contentType(MediaType.APPLICATION_JSON).content(CHANGE_PASSWORD_JSON))
                .andExpect(status().isUnauthorized());
        verify(authService, never()).changePassword(any(), any());
    }

    @Test
    void logoutAll_needsACsrfToken() throws Exception {
        mockMvc.perform(post("/api/users/me/logout-all").cookie(accessCookie()))
                .andExpect(status().isForbidden());
        verify(authService, never()).logoutEverywhere(anyString());
    }

    @Test
    void accessTokenIssuedBeforeLogoutAll_isRefused() throws Exception {
        User revoked = User.builder().id("u1").name("Madhu").email("madhu@example.com").passwordHash("x")
                .sessionsRevokedAt(java.time.Instant.parse("2026-11-11T10:00:05.700Z")).build();
        when(userDetailsService.loadUserById("u1")).thenReturn(new AppUserDetails(revoked));
        when(jwtUtil.extractIssuedAt("good-access")).thenReturn(java.time.Instant.parse("2026-11-11T10:00:04Z"));

        mockMvc.perform(get("/api/users/me").cookie(accessCookie()))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void accessTokenIssuedAfterLogoutAll_works() throws Exception {
        User revoked = User.builder().id("u1").name("Madhu").email("madhu@example.com").passwordHash("x")
                .sessionsRevokedAt(java.time.Instant.parse("2026-11-11T10:00:05.700Z")).build();
        when(userDetailsService.loadUserById("u1")).thenReturn(new AppUserDetails(revoked));
        // Same second as the revocation (JWT times are whole seconds): the fresh login after it.
        when(jwtUtil.extractIssuedAt("good-access")).thenReturn(java.time.Instant.parse("2026-11-11T10:00:05Z"));

        mockMvc.perform(get("/api/users/me").cookie(accessCookie()))
                .andExpect(status().isOk());
    }

    @Test
    void accessTokenForADeletedAccount_isTreatedAsLoggedOut() throws Exception {
        when(userDetailsService.loadUserById("u1"))
                .thenThrow(new org.springframework.security.core.userdetails.UsernameNotFoundException("gone"));

        mockMvc.perform(get("/api/users/me").cookie(accessCookie()))
                .andExpect(status().isUnauthorized());
    }
}
