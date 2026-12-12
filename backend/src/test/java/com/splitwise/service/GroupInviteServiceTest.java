package com.splitwise.service;

import com.splitwise.dto.GroupDtos.InviteLinkResponse;
import com.splitwise.dto.GroupDtos.JoinGroupResponse;
import com.splitwise.entity.Group;
import com.splitwise.entity.GroupInvite;
import com.splitwise.entity.GroupMember;
import com.splitwise.entity.User;
import com.splitwise.exception.BadRequestException;
import com.splitwise.exception.ForbiddenException;
import com.splitwise.repository.GroupInviteRepository;
import com.splitwise.repository.GroupMemberRepository;
import com.splitwise.repository.GroupRepository;
import com.splitwise.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class GroupInviteServiceTest {

    @Mock private GroupInviteRepository inviteRepository;
    @Mock private GroupRepository groupRepository;
    @Mock private GroupMemberRepository groupMemberRepository;
    @Mock private UserRepository userRepository;
    @Mock private NotificationService notificationService;

    private GroupInviteService service;
    private User madhu;
    private User newcomer;
    private Group group;

    @BeforeEach
    void setUp() {
        service = new GroupInviteService(inviteRepository, groupRepository, groupMemberRepository,
                userRepository, notificationService);
        madhu = User.builder().id("u1").name("Madhu").build();
        newcomer = User.builder().id("u2").name("Anna").build();
        group = Group.builder().id("g1").name("Trip").createdBy(madhu).build();
        when(groupRepository.findById("g1")).thenReturn(Optional.of(group));
        when(groupMemberRepository.findByGroupId("g1"))
                .thenReturn(new ArrayList<>(List.of(GroupMember.builder().group(group).user(madhu).build())));
        when(userRepository.findById("u2")).thenReturn(Optional.of(newcomer));
        when(userRepository.getReferenceById("u1")).thenReturn(madhu);
        when(inviteRepository.save(any(GroupInvite.class))).thenAnswer(i -> i.getArgument(0));
    }

    private GroupInvite invite(String token, Instant expiresAt, Instant revokedAt) {
        return GroupInvite.builder().group(group).createdBy(madhu).token(token)
                .expiresAt(expiresAt).revokedAt(revokedAt).build();
    }

    @Test
    void membersGetALongRandomLinkAndNonMembersAreRefused() {
        InviteLinkResponse link = service.getOrCreateLink("g1", "u1");
        assertTrue(link.token().length() >= 32);
        assertTrue(link.expiresAt().isAfter(Instant.now().plus(6, ChronoUnit.DAYS)));
        assertThrows(ForbiddenException.class, () -> service.getOrCreateLink("g1", "u2"));
    }

    @Test
    void anExistingActiveLinkIsReusedButAnExpiredOneIsReplaced() {
        when(inviteRepository.findByGroupId("g1"))
                .thenReturn(List.of(invite("old", Instant.now().plus(1, ChronoUnit.DAYS), null)));
        assertEquals("old", service.getOrCreateLink("g1", "u1").token());

        when(inviteRepository.findByGroupId("g1"))
                .thenReturn(List.of(invite("stale", Instant.now().minus(1, ChronoUnit.DAYS), null)));
        assertNotEquals("stale", service.getOrCreateLink("g1", "u1").token());
    }

    @Test
    void resetRevokesTheOldLinkAndIssuesANewOne() {
        GroupInvite old = invite("old", Instant.now().plus(1, ChronoUnit.DAYS), null);
        when(inviteRepository.findByGroupId("g1")).thenReturn(List.of(old));
        InviteLinkResponse fresh = service.resetLink("g1", "u1");
        assertNotNull(old.getRevokedAt());
        assertNotEquals("old", fresh.token());
    }

    @Test
    void acceptingAddsTheMemberAndNotifiesTheOthers() {
        when(inviteRepository.findByToken("tok")).thenReturn(Optional.of(invite("tok", Instant.now().plusSeconds(60), null)));
        JoinGroupResponse res = service.accept("tok", "u2");
        assertFalse(res.alreadyMember());
        assertEquals("g1", res.groupId());
        verify(groupMemberRepository).save(any(GroupMember.class));
        verify(notificationService).notify(anyString(), any(), anyString(), anyString());
    }

    @Test
    void acceptingTwiceDoesNotAddTwice() {
        when(inviteRepository.findByToken("tok")).thenReturn(Optional.of(invite("tok", Instant.now().plusSeconds(60), null)));
        when(groupMemberRepository.existsByGroupIdAndUserId("g1", "u2")).thenReturn(true);
        assertTrue(service.accept("tok", "u2").alreadyMember());
        verify(groupMemberRepository, never()).save(any(GroupMember.class));
    }

    @Test
    void expiredRevokedAndUnknownLinksAreRejected() {
        when(inviteRepository.findByToken("expired")).thenReturn(Optional.of(invite("expired", Instant.now().minusSeconds(1), null)));
        when(inviteRepository.findByToken("revoked")).thenReturn(Optional.of(invite("revoked", Instant.now().plusSeconds(60), Instant.now())));
        when(inviteRepository.findByToken("nope")).thenReturn(Optional.empty());
        for (String t : List.of("expired", "revoked", "nope")) {
            assertThrows(BadRequestException.class, () -> service.accept(t, "u2"));
            assertThrows(BadRequestException.class, () -> service.preview(t, null));
        }
    }

    @Test
    void openingTheLinkWhileLoggedInLeavesAnInvitationInNotifications() {
        when(inviteRepository.findByToken("tok")).thenReturn(Optional.of(invite("tok", Instant.now().plusSeconds(60), null)));

        service.preview("tok", "u2");
        verify(notificationService).notifyGroupInvite("u2", "Madhu invited you to join Trip", "g1", "tok");

        // Members and anonymous visitors get nothing.
        service.preview("tok", "u1");
        service.preview("tok", null);
        verify(notificationService, org.mockito.Mockito.times(1))
                .notifyGroupInvite(anyString(), anyString(), anyString(), anyString());
    }

    @Test
    void acceptingClearsThePendingInvitation() {
        when(inviteRepository.findByToken("tok")).thenReturn(Optional.of(invite("tok", Instant.now().plusSeconds(60), null)));
        service.accept("tok", "u2");
        verify(notificationService).markGroupInvitesRead("u2", "g1");
    }

    @Test
    void previewShowsGroupAndWhetherTheViewerAlreadyBelongs() {
        when(inviteRepository.findByToken("tok")).thenReturn(Optional.of(invite("tok", Instant.now().plusSeconds(60), null)));
        var anon = service.preview("tok", null);
        assertEquals("Trip", anon.groupName());
        assertEquals("Madhu", anon.invitedByName());
        assertEquals(1, anon.memberCount());
        assertFalse(anon.alreadyMember());
        assertTrue(service.preview("tok", "u1").alreadyMember());
    }
}
