package com.splitwise.controller;

import com.splitwise.dto.BillDtos.*;
import com.splitwise.security.AppUserDetails;
import com.splitwise.service.TableBillService;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.List;

@RestController
@RequestMapping("/api/groups/{groupId}/bills")
@RequiredArgsConstructor
public class TableBillController {

    private final TableBillService tableBillService;

    @PostMapping
    public ResponseEntity<BillResponse> create(@AuthenticationPrincipal AppUserDetails currentUser,
                                               @PathVariable String groupId,
                                               @Valid @RequestBody CreateBillRequest request) {
        return ResponseEntity.ok(tableBillService.createBill(groupId, currentUser.getUserId(), request));
    }

    // Bills still being claimed; finalized and cancelled ones live on as expenses / not at all.
    @GetMapping
    public ResponseEntity<List<BillResponse>> listOpen(@AuthenticationPrincipal AppUserDetails currentUser,
                                                       @PathVariable String groupId) {
        return ResponseEntity.ok(tableBillService.listOpenBills(groupId, currentUser.getUserId()));
    }

    @GetMapping("/{billId}")
    public ResponseEntity<BillResponse> get(@AuthenticationPrincipal AppUserDetails currentUser,
                                            @PathVariable String groupId,
                                            @PathVariable String billId) {
        return ResponseEntity.ok(tableBillService.getBill(groupId, billId, currentUser.getUserId()));
    }

    // Same no-transform reasoning as the notification stream: the /api proxy would otherwise
    // gzip and buffer it, and no update would reach the browser.
    @GetMapping(value = "/{billId}/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter stream(@AuthenticationPrincipal AppUserDetails currentUser,
                             @PathVariable String groupId,
                             @PathVariable String billId,
                             HttpServletResponse response) {
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-cache, no-transform");
        return tableBillService.subscribe(groupId, billId, currentUser.getUserId());
    }

    @PutMapping("/{billId}/items/{itemId}/claim")
    public ResponseEntity<BillResponse> setClaim(@AuthenticationPrincipal AppUserDetails currentUser,
                                                 @PathVariable String groupId,
                                                 @PathVariable String billId,
                                                 @PathVariable String itemId,
                                                 @RequestBody ClaimRequest request) {
        return ResponseEntity.ok(tableBillService.setClaim(
                groupId, billId, itemId, currentUser.getUserId(), request.claimed()));
    }

    @PostMapping("/{billId}/items")
    public ResponseEntity<BillResponse> addItem(@AuthenticationPrincipal AppUserDetails currentUser,
                                                @PathVariable String groupId,
                                                @PathVariable String billId,
                                                @Valid @RequestBody BillItemInput request) {
        return ResponseEntity.ok(tableBillService.addItem(groupId, billId, currentUser.getUserId(), request));
    }

    @DeleteMapping("/{billId}/items/{itemId}")
    public ResponseEntity<BillResponse> removeItem(@AuthenticationPrincipal AppUserDetails currentUser,
                                                   @PathVariable String groupId,
                                                   @PathVariable String billId,
                                                   @PathVariable String itemId) {
        return ResponseEntity.ok(tableBillService.removeItem(groupId, billId, itemId, currentUser.getUserId()));
    }

    @PostMapping("/{billId}/finalize")
    public ResponseEntity<BillResponse> finalizeBill(@AuthenticationPrincipal AppUserDetails currentUser,
                                                     @PathVariable String groupId,
                                                     @PathVariable String billId) {
        return ResponseEntity.ok(tableBillService.finalizeBill(groupId, billId, currentUser.getUserId()));
    }

    @PostMapping("/{billId}/cancel")
    public ResponseEntity<BillResponse> cancel(@AuthenticationPrincipal AppUserDetails currentUser,
                                               @PathVariable String groupId,
                                               @PathVariable String billId) {
        return ResponseEntity.ok(tableBillService.cancel(groupId, billId, currentUser.getUserId()));
    }
}
