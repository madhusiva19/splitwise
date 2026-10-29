package com.splitwise.controller;

import com.splitwise.dto.NotificationDtos.*;
import com.splitwise.security.AppUserDetails;
import com.splitwise.service.NotificationService;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.List;

@RestController
@RequestMapping("/api/notifications")
@RequiredArgsConstructor
public class NotificationController {

    private final NotificationService notificationService;

    @GetMapping
    public ResponseEntity<List<NotificationResponse>> listMine(@AuthenticationPrincipal AppUserDetails currentUser) {
        return ResponseEntity.ok(notificationService.listForUser(currentUser.getUserId()));
    }

    // Authenticated by the access_token cookie like every other endpoint. The frontend reads it
    // with fetch + a manual stream reader (not EventSource) so it can refresh an expired token
    // and reconnect itself.
    //
    // no-transform stops intermediaries from compressing the stream: the Next.js /api proxy
    // gzips responses by default, and gzip buffers, so no event would reach the browser until
    // the connection closed. Spring Security's default Cache-Control is skipped once this is set.
    @GetMapping(value = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter stream(@AuthenticationPrincipal AppUserDetails currentUser, HttpServletResponse response) {
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-cache, no-transform");
        return notificationService.subscribe(currentUser.getUserId());
    }

    @GetMapping("/unread-count")
    public ResponseEntity<UnreadCountResponse> getUnreadCount(@AuthenticationPrincipal AppUserDetails currentUser) {
        return ResponseEntity.ok(notificationService.getUnreadCount(currentUser.getUserId()));
    }

    @PatchMapping("/{notificationId}/read")
    public ResponseEntity<Void> markAsRead(@AuthenticationPrincipal AppUserDetails currentUser,
                                            @PathVariable String notificationId) {
        notificationService.markAsRead(notificationId, currentUser.getUserId());
        return ResponseEntity.noContent().build();
    }

    @PatchMapping("/read-all")
    public ResponseEntity<Void> markAllAsRead(@AuthenticationPrincipal AppUserDetails currentUser) {
        notificationService.markAllAsRead(currentUser.getUserId());
        return ResponseEntity.noContent().build();
    }
}
