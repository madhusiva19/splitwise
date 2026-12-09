package com.splitwise.controller;

import com.splitwise.dto.GroupDtos.InviteLinkResponse;
import com.splitwise.dto.GroupDtos.InvitePreviewResponse;
import com.splitwise.dto.GroupDtos.JoinGroupResponse;
import com.splitwise.security.AppUserDetails;
import com.splitwise.service.GroupInviteService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
public class InviteController {

    private final GroupInviteService inviteService;

    @PostMapping("/api/groups/{groupId}/invite-link")
    public ResponseEntity<InviteLinkResponse> getLink(@AuthenticationPrincipal AppUserDetails currentUser,
                                                      @PathVariable String groupId) {
        return ResponseEntity.ok(inviteService.getOrCreateLink(groupId, currentUser.getUserId()));
    }

    @PostMapping("/api/groups/{groupId}/invite-link/reset")
    public ResponseEntity<InviteLinkResponse> resetLink(@AuthenticationPrincipal AppUserDetails currentUser,
                                                        @PathVariable String groupId) {
        return ResponseEntity.ok(inviteService.resetLink(groupId, currentUser.getUserId()));
    }

    // Public (see SecurityConfig): the join page needs this before the visitor has an account.
    // currentUser is null when not logged in.
    @GetMapping("/api/invites/{token}")
    public ResponseEntity<InvitePreviewResponse> preview(@AuthenticationPrincipal AppUserDetails currentUser,
                                                         @PathVariable String token) {
        return ResponseEntity.ok(inviteService.preview(token, currentUser != null ? currentUser.getUserId() : null));
    }

    @PostMapping("/api/invites/{token}/accept")
    public ResponseEntity<JoinGroupResponse> accept(@AuthenticationPrincipal AppUserDetails currentUser,
                                                    @PathVariable String token) {
        return ResponseEntity.ok(inviteService.accept(token, currentUser.getUserId()));
    }
}
