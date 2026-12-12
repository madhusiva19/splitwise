package com.splitwise.controller;

import com.splitwise.dto.ShoppingDtos.AddShoppingItemRequest;
import com.splitwise.dto.ShoppingDtos.AssignShoppingItemRequest;
import com.splitwise.dto.ShoppingDtos.ShoppingItemResponse;
import com.splitwise.security.AppUserDetails;
import com.splitwise.service.ShoppingService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/groups/{groupId}/shopping")
@RequiredArgsConstructor
public class ShoppingController {

    private final ShoppingService shoppingService;

    @GetMapping
    public ResponseEntity<List<ShoppingItemResponse>> list(@AuthenticationPrincipal AppUserDetails user,
                                                           @PathVariable String groupId) {
        return ResponseEntity.ok(shoppingService.list(groupId, user.getUserId()));
    }

    @PostMapping
    public ResponseEntity<ShoppingItemResponse> add(@AuthenticationPrincipal AppUserDetails user,
                                                    @PathVariable String groupId,
                                                    @Valid @RequestBody AddShoppingItemRequest request) {
        return ResponseEntity.ok(shoppingService.add(groupId, user.getUserId(), request));
    }

    @PutMapping("/{itemId}/assignee")
    public ResponseEntity<ShoppingItemResponse> assign(@AuthenticationPrincipal AppUserDetails user,
                                                       @PathVariable String groupId,
                                                       @PathVariable String itemId,
                                                       @RequestBody AssignShoppingItemRequest request) {
        return ResponseEntity.ok(shoppingService.assign(groupId, itemId, user.getUserId(), request));
    }

    @PostMapping("/{itemId}/bought")
    public ResponseEntity<ShoppingItemResponse> markBought(@AuthenticationPrincipal AppUserDetails user,
                                                           @PathVariable String groupId,
                                                           @PathVariable String itemId) {
        return ResponseEntity.ok(shoppingService.markBought(groupId, itemId, user.getUserId()));
    }

    @PostMapping("/{itemId}/reopen")
    public ResponseEntity<ShoppingItemResponse> reopen(@AuthenticationPrincipal AppUserDetails user,
                                                       @PathVariable String groupId,
                                                       @PathVariable String itemId) {
        return ResponseEntity.ok(shoppingService.reopen(groupId, itemId, user.getUserId()));
    }

    @DeleteMapping("/{itemId}")
    public ResponseEntity<Void> delete(@AuthenticationPrincipal AppUserDetails user,
                                       @PathVariable String groupId,
                                       @PathVariable String itemId) {
        shoppingService.delete(groupId, itemId, user.getUserId());
        return ResponseEntity.noContent().build();
    }
}
