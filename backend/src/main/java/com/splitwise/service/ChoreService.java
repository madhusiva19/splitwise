package com.splitwise.service;

import com.splitwise.dto.ChoreDtos.AssignChoreRequest;
import com.splitwise.dto.ChoreDtos.ChoreResponse;
import com.splitwise.dto.ChoreDtos.CreateChoreRequest;
import com.splitwise.entity.Chore;
import com.splitwise.entity.ChoreCompletion;
import com.splitwise.entity.ChoreRepeat;
import com.splitwise.entity.Group;
import com.splitwise.entity.GroupMember;
import com.splitwise.entity.GroupType;
import com.splitwise.entity.NotificationType;
import com.splitwise.entity.User;
import com.splitwise.exception.BadRequestException;
import com.splitwise.exception.ResourceNotFoundException;
import com.splitwise.repository.ChoreCompletionRepository;
import com.splitwise.repository.ChoreRepository;
import com.splitwise.repository.GroupMemberRepository;
import com.splitwise.repository.GroupRepository;
import com.splitwise.util.ValidationUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Household chores. A chore is one row. Marking a repeating chore done records a completion and
 * moves the row to its next due date (and to the next member if it rotates); a one-off chore
 * just becomes done. Dates are the server's local calendar days.
 */
@Service
public class ChoreService {

    private static final Logger log = LoggerFactory.getLogger(ChoreService.class);

    private final ChoreRepository choreRepository;
    private final ChoreCompletionRepository completionRepository;
    private final GroupRepository groupRepository;
    private final GroupMemberRepository groupMemberRepository;
    private final NotificationService notificationService;
    private final Clock clock;

    @Autowired
    public ChoreService(ChoreRepository choreRepository, ChoreCompletionRepository completionRepository,
                        GroupRepository groupRepository, GroupMemberRepository groupMemberRepository,
                        NotificationService notificationService) {
        this(choreRepository, completionRepository, groupRepository, groupMemberRepository,
                notificationService, Clock.systemDefaultZone());
    }

    ChoreService(ChoreRepository choreRepository, ChoreCompletionRepository completionRepository,
                 GroupRepository groupRepository, GroupMemberRepository groupMemberRepository,
                 NotificationService notificationService, Clock clock) {
        this.choreRepository = choreRepository;
        this.completionRepository = completionRepository;
        this.groupRepository = groupRepository;
        this.groupMemberRepository = groupMemberRepository;
        this.notificationService = notificationService;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<ChoreResponse> list(String groupId, String requesterId) {
        loadHousehold(groupId, requesterId);
        List<Chore> chores = choreRepository.findByGroupId(groupId);
        Map<String, ChoreCompletion> lastByChore = completionRepository
                .findByChoreIdIn(chores.stream().map(Chore::getId).toList()).stream()
                .collect(Collectors.toMap(c -> c.getChore().getId(), c -> c,
                        (a, b) -> a.getCompletedAt().isAfter(b.getCompletedAt()) ? a : b));
        return chores.stream().map(c -> toResponse(c, lastByChore.get(c.getId()))).toList();
    }

    @Transactional
    public ChoreResponse create(String groupId, String requesterId, CreateChoreRequest req) {
        Loaded l = loadHousehold(groupId, requesterId);
        String title = req.title().trim();
        if (title.isEmpty()) throw new BadRequestException("Enter the chore");
        ChoreRepeat repeat = req.repeat() != null ? req.repeat() : ChoreRepeat.NONE;
        // A repeating chore needs a date to repeat from.
        LocalDate due = req.dueDate() != null ? req.dueDate()
                : repeat != ChoreRepeat.NONE ? LocalDate.now(clock) : null;
        User assignee = resolveAssignee(l.members, req.assignedToUserId());
        boolean rotate = repeat != ChoreRepeat.NONE && Boolean.TRUE.equals(req.rotate());
        if (rotate && assignee == null) {
            throw new BadRequestException("Pick who starts, so the chore can rotate from them");
        }

        Chore chore = choreRepository.save(Chore.builder()
                .group(l.group).title(title).assignedTo(assignee).dueDate(due)
                .repeat(repeat).rotate(rotate).createdBy(userOf(l.members, requesterId)).build());
        notifyAssignee(chore, requesterId);
        return toResponse(chore, null);
    }

    @Transactional
    public ChoreResponse assign(String groupId, String choreId, String requesterId, AssignChoreRequest req) {
        Loaded l = loadHousehold(groupId, requesterId);
        Chore chore = requireChore(groupId, choreId);
        User assignee = resolveAssignee(l.members, req.assignedToUserId());
        boolean changed = (assignee == null) != (chore.getAssignedTo() == null)
                || (assignee != null && !assignee.getId().equals(chore.getAssignedTo().getId()));
        chore.setAssignedTo(assignee);
        if (assignee == null) chore.setRotate(false); // nobody to rotate from
        chore = choreRepository.save(chore);
        if (changed) notifyAssignee(chore, requesterId);
        return toResponse(chore, lastCompletion(chore));
    }

    @Transactional
    public ChoreResponse markDone(String groupId, String choreId, String requesterId) {
        Loaded l = loadHousehold(groupId, requesterId);
        Chore chore = requireChore(groupId, choreId);
        if (chore.isDone()) return toResponse(chore, lastCompletion(chore));

        ChoreCompletion completion = completionRepository.save(ChoreCompletion.builder()
                .chore(chore).completedBy(userOf(l.members, requesterId))
                .completedAt(Instant.now(clock)).dueDate(chore.getDueDate()).build());

        if (chore.getRepeat() == ChoreRepeat.NONE) {
            chore.setDone(true);
        } else {
            chore.setDueDate(nextDueDate(chore.getDueDate(), chore.getRepeat()));
            if (chore.isRotate()) {
                User next = nextMember(l.members, chore.getAssignedTo());
                chore.setAssignedTo(next);
            }
        }
        chore = choreRepository.save(chore);
        if (chore.isRotate()) notifyAssignee(chore, requesterId);
        return toResponse(chore, completion);
    }

    /** Puts a finished one-off chore back on the list. */
    @Transactional
    public ChoreResponse reopen(String groupId, String choreId, String requesterId) {
        loadHousehold(groupId, requesterId);
        Chore chore = requireChore(groupId, choreId);
        chore.setDone(false);
        chore = choreRepository.save(chore);
        return toResponse(chore, lastCompletion(chore));
    }

    @Transactional
    public void delete(String groupId, String choreId, String requesterId) {
        loadHousehold(groupId, requesterId);
        Chore chore = requireChore(groupId, choreId);
        completionRepository.deleteAll(completionRepository.findByChoreIdOrderByCompletedAtDesc(choreId));
        choreRepository.delete(chore);
    }

    // ---- helpers ----

    /** The due date after this one, never in the past: a chore done late doesn't pile up. */
    LocalDate nextDueDate(LocalDate due, ChoreRepeat repeat) {
        LocalDate today = LocalDate.now(clock);
        int step = repeat == ChoreRepeat.WEEKLY ? 7 : 1;
        LocalDate next = (due != null ? due : today).plusDays(step);
        while (!next.isAfter(today)) next = next.plusDays(step);
        return next;
    }

    /** Next person in the order they joined, wrapping round. */
    private User nextMember(List<GroupMember> members, User current) {
        List<User> order = members.stream()
                .sorted(Comparator.comparing(GroupMember::getJoinedAt, Comparator.nullsLast(Comparator.naturalOrder()))
                        .thenComparing(m -> m.getUser().getId()))
                .map(GroupMember::getUser).toList();
        if (current == null) return order.get(0);
        for (int i = 0; i < order.size(); i++) {
            if (order.get(i).getId().equals(current.getId())) return order.get((i + 1) % order.size());
        }
        return order.get(0); // the assignee left the group
    }

    private record Loaded(Group group, List<GroupMember> members) {}

    private Loaded loadHousehold(String groupId, String requesterId) {
        Group group = groupRepository.findById(groupId)
                .orElseThrow(() -> new ResourceNotFoundException("Group not found"));
        List<GroupMember> members = groupMemberRepository.findByGroupId(groupId);
        ValidationUtil.requireMembership(members, requesterId);
        if (group.getGroupType() != GroupType.HOUSEHOLD) {
            throw new BadRequestException("Chores are for household groups");
        }
        return new Loaded(group, members);
    }

    private Chore requireChore(String groupId, String choreId) {
        Chore chore = choreRepository.findById(choreId)
                .orElseThrow(() -> new ResourceNotFoundException("Chore not found"));
        if (!chore.getGroup().getId().equals(groupId)) throw new ResourceNotFoundException("Chore not found");
        return chore;
    }

    private ChoreCompletion lastCompletion(Chore chore) {
        return completionRepository.findByChoreIdOrderByCompletedAtDesc(chore.getId()).stream().findFirst().orElse(null);
    }

    private User resolveAssignee(List<GroupMember> members, String assigneeId) {
        if (assigneeId == null || assigneeId.isBlank()) return null;
        return members.stream().map(GroupMember::getUser).filter(u -> u.getId().equals(assigneeId)).findFirst()
                .orElseThrow(() -> new BadRequestException("That person isn't in this group"));
    }

    private User userOf(List<GroupMember> members, String userId) {
        return members.stream().map(GroupMember::getUser).filter(u -> u.getId().equals(userId)).findFirst()
                .orElseThrow(() -> new ResourceNotFoundException("Membership not found"));
    }

    private void notifyAssignee(Chore chore, String actorId) {
        User assignee = chore.getAssignedTo();
        if (assignee == null || assignee.getId().equals(actorId)) return;
        try {
            String due = chore.getDueDate() != null ? " (due " + chore.getDueDate() + ")" : "";
            notificationService.notify(assignee.getId(), NotificationType.CHORE_ASSIGNED,
                    "It's your turn: " + chore.getTitle() + due + " in " + chore.getGroup().getName(),
                    chore.getGroup().getId());
        } catch (Exception e) {
            log.warn("Failed to send CHORE_ASSIGNED notification for chore {}", chore.getId(), e);
        }
    }

    private ChoreResponse toResponse(Chore c, ChoreCompletion last) {
        return new ChoreResponse(
                c.getId(), c.getTitle(),
                c.getAssignedTo() != null ? c.getAssignedTo().getId() : null,
                c.getAssignedTo() != null ? c.getAssignedTo().getName() : null,
                c.getDueDate(), c.getRepeat(), c.isRotate(), c.isDone(),
                last != null ? last.getCompletedBy().getName() : null,
                last != null ? last.getCompletedAt() : null,
                c.getCreatedAt());
    }
}
