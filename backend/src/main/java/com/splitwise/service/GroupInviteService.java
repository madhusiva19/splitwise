package com.splitwise.service;

import com.splitwise.dto.GroupDtos.InviteLinkResponse;
import com.splitwise.dto.GroupDtos.InvitePreviewResponse;
import com.splitwise.dto.GroupDtos.JoinGroupResponse;
import com.splitwise.entity.Group;
import com.splitwise.entity.GroupInvite;
import com.splitwise.entity.GroupMember;
import com.splitwise.entity.NotificationType;
import com.splitwise.entity.User;
import com.splitwise.exception.BadRequestException;
import com.splitwise.exception.ResourceNotFoundException;
import com.splitwise.repository.GroupInviteRepository;
import com.splitwise.repository.GroupMemberRepository;
import com.splitwise.repository.GroupRepository;
import com.splitwise.repository.UserRepository;
import com.splitwise.util.ValidationUtil;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Optional;

/**
 * Join-by-link: a member shares /join/{token} (as a link or QR code). Someone without an account
 * signs up first, then lands on the same page and taps "Join". The token is the only secret, so
 * it is long and random, expires, and can be replaced by the group's members at any time.
 */
@Service
@RequiredArgsConstructor
public class GroupInviteService {

    private static final Logger log = LoggerFactory.getLogger(GroupInviteService.class);
    static final Duration LINK_LIFETIME = Duration.ofDays(7);
    private static final SecureRandom RANDOM = new SecureRandom();

    private final GroupInviteRepository inviteRepository;
    private final GroupRepository groupRepository;
    private final GroupMemberRepository groupMemberRepository;
    private final UserRepository userRepository;
    private final NotificationService notificationService;

    /** The group's current link, or a new one if there is none or it has expired. */
    @Transactional
    public InviteLinkResponse getOrCreateLink(String groupId, String requesterUserId) {
        Group group = requireGroupAsMember(groupId, requesterUserId);
        Instant now = Instant.now();
        Optional<GroupInvite> active = inviteRepository.findByGroupId(groupId).stream()
                .filter(i -> i.isActive(now))
                .findFirst();
        GroupInvite invite = active.orElseGet(() -> createInvite(group, requesterUserId, now));
        return new InviteLinkResponse(invite.getToken(), invite.getExpiresAt());
    }

    /** Kills the current link (e.g. it was posted somewhere public) and issues a new one. */
    @Transactional
    public InviteLinkResponse resetLink(String groupId, String requesterUserId) {
        Group group = requireGroupAsMember(groupId, requesterUserId);
        Instant now = Instant.now();
        List<GroupInvite> existing = inviteRepository.findByGroupId(groupId);
        existing.stream().filter(i -> i.getRevokedAt() == null).forEach(i -> i.setRevokedAt(now));
        inviteRepository.saveAll(existing);
        GroupInvite fresh = createInvite(group, requesterUserId, now);
        return new InviteLinkResponse(fresh.getToken(), fresh.getExpiresAt());
    }

    /** Public: what the join page shows before sign-in. {@code viewerUserId} may be null. */
    @Transactional
    public InvitePreviewResponse preview(String token, String viewerUserId) {
        GroupInvite invite = requireActive(token);
        Group group = invite.getGroup();
        List<GroupMember> members = groupMemberRepository.findByGroupId(group.getId());
        boolean already = viewerUserId != null
                && members.stream().anyMatch(m -> m.getUser().getId().equals(viewerUserId));
        // A logged-in visitor who isn't in the group yet gets the invitation kept in their
        // notifications, so it's still there if they close the page or log in again later.
        if (viewerUserId != null && !already) {
            try {
                notificationService.notifyGroupInvite(viewerUserId,
                        invite.getCreatedBy().getName() + " invited you to join " + group.getName(),
                        group.getId(), invite.getToken());
            } catch (Exception e) {
                log.warn("Failed to save invitation notification for group {}", group.getId(), e);
            }
        }
        return new InvitePreviewResponse(group.getName(), invite.getCreatedBy().getName(), members.size(), already);
    }

    @Transactional
    public JoinGroupResponse accept(String token, String userId) {
        GroupInvite invite = requireActive(token);
        Group group = invite.getGroup();
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));

        // Opening the link twice (or from a second device) is harmless.
        if (groupMemberRepository.existsByGroupIdAndUserId(group.getId(), userId)) {
            notificationService.markGroupInvitesRead(userId, group.getId());
            return new JoinGroupResponse(group.getId(), group.getName(), true);
        }

        groupMemberRepository.save(GroupMember.builder().group(group).user(user).build());
        notificationService.markGroupInvitesRead(userId, group.getId());

        for (GroupMember m : groupMemberRepository.findByGroupId(group.getId())) {
            if (m.getUser().getId().equals(userId)) continue;
            try {
                notificationService.notify(m.getUser().getId(), NotificationType.ADDED_TO_GROUP,
                        user.getName() + " joined " + group.getName() + " using the invite link", group.getId());
            } catch (Exception e) {
                log.warn("Failed to send join notification for group {}", group.getId(), e);
            }
        }
        return new JoinGroupResponse(group.getId(), group.getName(), false);
    }

    private GroupInvite requireActive(String token) {
        // One message for unknown, expired and revoked links, so a guesser learns nothing.
        GroupInvite invite = inviteRepository.findByToken(token)
                .filter(i -> i.isActive(Instant.now()))
                .orElseThrow(() -> new BadRequestException("This invite link is no longer valid — ask for a new one"));
        return invite;
    }

    private Group requireGroupAsMember(String groupId, String userId) {
        Group group = groupRepository.findById(groupId)
                .orElseThrow(() -> new ResourceNotFoundException("Group not found"));
        ValidationUtil.requireMembership(groupMemberRepository.findByGroupId(groupId), userId);
        return group;
    }

    private GroupInvite createInvite(Group group, String creatorUserId, Instant now) {
        byte[] bytes = new byte[24];
        RANDOM.nextBytes(bytes);
        return inviteRepository.save(GroupInvite.builder()
                .group(group)
                .createdBy(userRepository.getReferenceById(creatorUserId))
                .token(Base64.getUrlEncoder().withoutPadding().encodeToString(bytes))
                .expiresAt(now.plus(LINK_LIFETIME))
                .build());
    }
}
