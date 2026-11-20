package com.splitwise.controller;

import com.splitwise.dto.ExportDtos.GroupSummary;
import com.splitwise.dto.GroupDtos.*;
import com.splitwise.exception.BadRequestException;
import com.splitwise.security.AppUserDetails;
import com.splitwise.service.GroupService;
import com.splitwise.service.GroupSummaryPdfRenderer;
import com.splitwise.service.GroupSummaryService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;

@RestController
@RequestMapping("/api/groups")
@RequiredArgsConstructor
public class GroupController {

    private final GroupService groupService;
    private final GroupSummaryService groupSummaryService;

    @PostMapping
    public ResponseEntity<GroupResponse> createGroup(@AuthenticationPrincipal AppUserDetails currentUser,
                                                       @Valid @RequestBody CreateGroupRequest request) {
        return ResponseEntity.ok(groupService.createGroup(currentUser.getUserId(), request));
    }

    @GetMapping
    public ResponseEntity<List<GroupSummaryResponse>> listMyGroups(@AuthenticationPrincipal AppUserDetails currentUser) {
        return ResponseEntity.ok(groupService.listMyGroups(currentUser.getUserId()));
    }

    @GetMapping("/{groupId}")
    public ResponseEntity<GroupResponse> getGroup(@AuthenticationPrincipal AppUserDetails currentUser,
                                                    @PathVariable String groupId) {
        return ResponseEntity.ok(groupService.getGroup(groupId, currentUser.getUserId()));
    }

    @PostMapping("/{groupId}/members")
    public ResponseEntity<GroupResponse> addMember(@AuthenticationPrincipal AppUserDetails currentUser,
                                                     @PathVariable String groupId,
                                                     @Valid @RequestBody AddMemberRequest request) {
        return ResponseEntity.ok(groupService.addMember(groupId, currentUser.getUserId(), request));
    }

    @PutMapping("/{groupId}/weights")
    public ResponseEntity<GroupResponse> updateWeights(@AuthenticationPrincipal AppUserDetails currentUser,
                                                       @PathVariable String groupId,
                                                       @Valid @RequestBody UpdateWeightsRequest request) {
        return ResponseEntity.ok(groupService.updateWeights(groupId, currentUser.getUserId(), request));
    }

    @DeleteMapping("/{groupId}")
    public ResponseEntity<Void> deleteGroup(@AuthenticationPrincipal AppUserDetails currentUser,
                                             @PathVariable String groupId) {
        groupService.deleteGroup(groupId, currentUser.getUserId());
        return ResponseEntity.noContent().build();
    }

    /**
     * Group summary as a PDF download. {@code tz} is the viewer's IANA time zone (e.g.
     * Asia/Colombo) so dates match what they see in the app; it defaults to UTC.
     */
    @GetMapping(value = "/{groupId}/summary.pdf", produces = MediaType.APPLICATION_PDF_VALUE)
    public ResponseEntity<byte[]> exportSummaryPdf(@AuthenticationPrincipal AppUserDetails currentUser,
                                                   @PathVariable String groupId,
                                                   @RequestParam(name = "tz", required = false) String tz) {
        ZoneId zone = parseZone(tz);
        GroupSummary summary = groupSummaryService.build(groupId, currentUser.getUserId(), zone);
        byte[] pdf = GroupSummaryPdfRenderer.render(summary);

        String fileName = safeFileName(summary.groupName()) + "-summary-"
                + LocalDate.now(zone) + ".pdf";
        // safeFileName keeps it ASCII, so the plain filename="..." form works in every browser.
        ContentDisposition disposition = ContentDisposition.attachment()
                .filename(fileName)
                .build();
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_PDF)
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .body(pdf);
    }

    private static ZoneId parseZone(String tz) {
        if (tz == null || tz.isBlank()) return ZoneOffset.UTC;
        try {
            return ZoneId.of(tz);
        } catch (DateTimeException e) {
            throw new BadRequestException("Unknown time zone: " + tz);
        }
    }

    static String safeFileName(String name) {
        String cleaned = name == null ? "" : name.trim().replaceAll("[^A-Za-z0-9]+", "-").replaceAll("^-+|-+$", "");
        return cleaned.isEmpty() ? "group" : cleaned.toLowerCase(Locale.ROOT);
    }

    @DeleteMapping("/{groupId}/members/me")
    public ResponseEntity<Void> leaveGroup(@AuthenticationPrincipal AppUserDetails currentUser,
                                            @PathVariable String groupId) {
        groupService.leaveGroup(groupId, currentUser.getUserId());
        return ResponseEntity.noContent().build();
    }
}
