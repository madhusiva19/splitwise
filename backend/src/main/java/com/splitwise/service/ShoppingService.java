package com.splitwise.service;

import com.splitwise.dto.ShoppingDtos.AddShoppingItemRequest;
import com.splitwise.dto.ShoppingDtos.AssignShoppingItemRequest;
import com.splitwise.dto.ShoppingDtos.ShoppingItemResponse;
import com.splitwise.entity.Group;
import com.splitwise.entity.GroupMember;
import com.splitwise.entity.GroupType;
import com.splitwise.entity.NotificationType;
import com.splitwise.entity.ShoppingItem;
import com.splitwise.entity.User;
import com.splitwise.exception.BadRequestException;
import com.splitwise.exception.ResourceNotFoundException;
import com.splitwise.repository.GroupMemberRepository;
import com.splitwise.repository.GroupRepository;
import com.splitwise.repository.ShoppingItemRepository;
import com.splitwise.util.ValidationUtil;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;

/** The shared shopping list of a household or travel group. Any member can change any item. */
@Service
@RequiredArgsConstructor
public class ShoppingService {

    private static final Logger log = LoggerFactory.getLogger(ShoppingService.class);

    private final ShoppingItemRepository itemRepository;
    private final GroupRepository groupRepository;
    private final GroupMemberRepository groupMemberRepository;
    private final NotificationService notificationService;

    @Transactional(readOnly = true)
    public List<ShoppingItemResponse> list(String groupId, String requesterId) {
        loadGroupAndMembers(groupId, requesterId);
        return itemRepository.findByGroupIdOrderByCreatedAtDesc(groupId).stream().map(this::toResponse).toList();
    }

    @Transactional
    public ShoppingItemResponse add(String groupId, String requesterId, AddShoppingItemRequest req) {
        Loaded l = loadGroupAndMembers(groupId, requesterId);
        String name = req.name().trim();
        if (name.isEmpty()) throw new BadRequestException("Enter what to buy");
        User assignee = resolveAssignee(l.members, req.assignedToUserId());

        ShoppingItem item = itemRepository.save(ShoppingItem.builder()
                .group(l.group)
                .name(name)
                .quantity(blankToNull(req.quantity()))
                .addedBy(userOf(l.members, requesterId))
                .assignedTo(assignee)
                .build());
        notifyAssignee(item, requesterId);
        return toResponse(item);
    }

    @Transactional
    public ShoppingItemResponse assign(String groupId, String itemId, String requesterId, AssignShoppingItemRequest req) {
        Loaded l = loadGroupAndMembers(groupId, requesterId);
        ShoppingItem item = requireItem(groupId, itemId);
        User assignee = resolveAssignee(l.members, req.assignedToUserId());
        boolean changed = (assignee == null) != (item.getAssignedTo() == null)
                || (assignee != null && !assignee.getId().equals(item.getAssignedTo().getId()));
        item.setAssignedTo(assignee);
        item = itemRepository.save(item);
        if (changed) notifyAssignee(item, requesterId);
        return toResponse(item);
    }

    @Transactional
    public ShoppingItemResponse markBought(String groupId, String itemId, String requesterId) {
        Loaded l = loadGroupAndMembers(groupId, requesterId);
        ShoppingItem item = requireItem(groupId, itemId);
        if (!item.isBought()) {
            item.setBought(true);
            item.setBoughtBy(userOf(l.members, requesterId));
            item.setBoughtAt(Instant.now());
        }
        return toResponse(itemRepository.save(item));
    }

    @Transactional
    public ShoppingItemResponse reopen(String groupId, String itemId, String requesterId) {
        loadGroupAndMembers(groupId, requesterId);
        ShoppingItem item = requireItem(groupId, itemId);
        item.setBought(false);
        item.setBoughtBy(null);
        item.setBoughtAt(null);
        return toResponse(itemRepository.save(item));
    }

    @Transactional
    public void delete(String groupId, String itemId, String requesterId) {
        loadGroupAndMembers(groupId, requesterId);
        itemRepository.delete(requireItem(groupId, itemId));
    }

    // ---- helpers ----

    private record Loaded(Group group, List<GroupMember> members) {}

    private Loaded loadGroupAndMembers(String groupId, String requesterId) {
        Group group = groupRepository.findById(groupId)
                .orElseThrow(() -> new ResourceNotFoundException("Group not found"));
        List<GroupMember> members = groupMemberRepository.findByGroupId(groupId);
        ValidationUtil.requireMembership(members, requesterId);
        if (group.getGroupType() == GroupType.FRIENDS) {
            throw new BadRequestException("Shopping lists are for household and travel groups");
        }
        return new Loaded(group, members);
    }

    private ShoppingItem requireItem(String groupId, String itemId) {
        ShoppingItem item = itemRepository.findById(itemId)
                .orElseThrow(() -> new ResourceNotFoundException("Item not found"));
        // An id from another group looks the same as a missing one.
        if (!item.getGroup().getId().equals(groupId)) throw new ResourceNotFoundException("Item not found");
        return item;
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

    private void notifyAssignee(ShoppingItem item, String actorId) {
        User assignee = item.getAssignedTo();
        if (assignee == null || assignee.getId().equals(actorId)) return;
        try {
            notificationService.notify(assignee.getId(), NotificationType.SHOPPING_ASSIGNED,
                    item.getAddedBy().getName() + " asked you to buy " + item.getName()
                            + " for " + item.getGroup().getName(),
                    item.getGroup().getId());
        } catch (Exception e) {
            log.warn("Failed to send SHOPPING_ASSIGNED notification for item {}", item.getId(), e);
        }
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    private ShoppingItemResponse toResponse(ShoppingItem i) {
        return new ShoppingItemResponse(
                i.getId(), i.getName(), i.getQuantity(),
                i.getAddedBy().getId(), i.getAddedBy().getName(),
                i.getAssignedTo() != null ? i.getAssignedTo().getId() : null,
                i.getAssignedTo() != null ? i.getAssignedTo().getName() : null,
                i.isBought(),
                i.getBoughtBy() != null ? i.getBoughtBy().getName() : null,
                i.getBoughtAt(), i.getCreatedAt());
    }
}
