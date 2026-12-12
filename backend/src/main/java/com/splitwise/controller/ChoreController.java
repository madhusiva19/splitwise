package com.splitwise.controller;

import com.splitwise.dto.ChoreDtos.AssignChoreRequest;
import com.splitwise.dto.ChoreDtos.ChoreResponse;
import com.splitwise.dto.ChoreDtos.CreateChoreRequest;
import com.splitwise.security.AppUserDetails;
import com.splitwise.service.ChoreService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/groups/{groupId}/chores")
@RequiredArgsConstructor
public class ChoreController {

    private final ChoreService choreService;

    @GetMapping
    public ResponseEntity<List<ChoreResponse>> list(@AuthenticationPrincipal AppUserDetails user,
                                                    @PathVariable String groupId) {
        return ResponseEntity.ok(choreService.list(groupId, user.getUserId()));
    }

    @PostMapping
    public ResponseEntity<ChoreResponse> create(@AuthenticationPrincipal AppUserDetails user,
                                                @PathVariable String groupId,
                                                @Valid @RequestBody CreateChoreRequest request) {
        return ResponseEntity.ok(choreService.create(groupId, user.getUserId(), request));
    }

    @PutMapping("/{choreId}/assignee")
    public ResponseEntity<ChoreResponse> assign(@AuthenticationPrincipal AppUserDetails user,
                                                @PathVariable String groupId, @PathVariable String choreId,
                                                @RequestBody AssignChoreRequest request) {
        return ResponseEntity.ok(choreService.assign(groupId, choreId, user.getUserId(), request));
    }

    @PostMapping("/{choreId}/done")
    public ResponseEntity<ChoreResponse> markDone(@AuthenticationPrincipal AppUserDetails user,
                                                  @PathVariable String groupId, @PathVariable String choreId) {
        return ResponseEntity.ok(choreService.markDone(groupId, choreId, user.getUserId()));
    }

    @PostMapping("/{choreId}/reopen")
    public ResponseEntity<ChoreResponse> reopen(@AuthenticationPrincipal AppUserDetails user,
                                                @PathVariable String groupId, @PathVariable String choreId) {
        return ResponseEntity.ok(choreService.reopen(groupId, choreId, user.getUserId()));
    }

    @DeleteMapping("/{choreId}")
    public ResponseEntity<Void> delete(@AuthenticationPrincipal AppUserDetails user,
                                       @PathVariable String groupId, @PathVariable String choreId) {
        choreService.delete(groupId, choreId, user.getUserId());
        return ResponseEntity.noContent().build();
    }
}
