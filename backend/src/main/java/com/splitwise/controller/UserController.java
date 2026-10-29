package com.splitwise.controller;

import com.splitwise.dto.AuthDtos.AuthResponse;
import com.splitwise.dto.UserDtos.UserSearchResult;
import com.splitwise.security.AppUserDetails;
import com.splitwise.service.UserService;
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
}
