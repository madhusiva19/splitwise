package com.splitwise.controller;

import com.splitwise.dto.AuthDtos.AuthResponse;
import com.splitwise.dto.AuthDtos.ChangePasswordRequest;
import com.splitwise.mail.VerificationMailer;
import jakarta.validation.Valid;
import com.splitwise.dto.UserDtos.UserSearchResult;
import com.splitwise.security.AppUserDetails;
import com.splitwise.security.AuthCookies;
import com.splitwise.service.AuthService;
import com.splitwise.service.UserService;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/users")
@RequiredArgsConstructor
public class UserController {

    private final UserService userService;
    private final AuthService authService;
    private final AuthCookies authCookies;
    private final VerificationMailer mailer;

    // Lets the frontend ask "who am I / am I logged in?" now that it can't look at a token.
    // 401 (from the security layer) means not logged in.
    @GetMapping("/me")
    public ResponseEntity<AuthResponse> me(@AuthenticationPrincipal AppUserDetails currentUser) {
        var user = currentUser.getUser();
        return ResponseEntity.ok(new AuthResponse(user.getId(), user.getName(), user.getEmail()));
    }

    @GetMapping("/search")
    public ResponseEntity<List<UserSearchResult>> searchUsers(@AuthenticationPrincipal AppUserDetails currentUser,
                                                                 @RequestParam String q) {
        return ResponseEntity.ok(userService.searchUsers(q, currentUser.getUserId()));
    }

    // Under /api/users (not /api/auth) on purpose: it needs a logged-in user and a CSRF token,
    // so another site can't trigger it.
    @PostMapping("/me/logout-all")
    public ResponseEntity<Void> logoutEverywhere(@AuthenticationPrincipal AppUserDetails currentUser,
                                                 HttpServletResponse response) {
        authService.logoutEverywhere(currentUser.getUserId());
        authCookies.clearTokens(response);
        return ResponseEntity.noContent().build();
    }

    // Needs the current password. Other devices are signed out; this one gets new cookies.
    @PostMapping("/me/password")
    public ResponseEntity<AuthResponse> changePassword(@AuthenticationPrincipal AppUserDetails currentUser,
                                                       @Valid @RequestBody ChangePasswordRequest request,
                                                       HttpServletResponse response) {
        AuthService.ChangedPassword changed = authService.changePassword(currentUser.getUserId(), request);
        authCookies.setTokens(response, changed.session().accessToken(), changed.session().refreshToken());
        mailer.sendPasswordChanged(changed.notice().email(), changed.notice().name());
        return ResponseEntity.ok(changed.session().user());
    }
}
