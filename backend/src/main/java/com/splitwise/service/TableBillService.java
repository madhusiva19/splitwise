package com.splitwise.service;

import com.splitwise.dto.BillDtos.*;
import com.splitwise.dto.ExpenseDtos.CreateExpenseRequest;
import com.splitwise.dto.ExpenseDtos.ExpenseShareInput;
import com.splitwise.entity.ExpenseCategory;
import com.splitwise.entity.Group;
import com.splitwise.entity.GroupMember;
import com.splitwise.entity.NotificationType;
import com.splitwise.entity.SplitType;
import com.splitwise.entity.TableBill;
import com.splitwise.entity.TableBillClaim;
import com.splitwise.entity.TableBillItem;
import com.splitwise.entity.TableBillStatus;
import com.splitwise.entity.User;
import com.splitwise.exception.BadRequestException;
import com.splitwise.exception.ForbiddenException;
import com.splitwise.exception.ResourceNotFoundException;
import com.splitwise.repository.GroupMemberRepository;
import com.splitwise.repository.GroupRepository;
import com.splitwise.repository.TableBillRepository;
import com.splitwise.util.ValidationUtil;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

// Live bill-splitting at the table. One member (the creator, who is also the payer) enters the
// bill; every member can claim the items they had; the creator finalizes it into a normal
// EXACT-split expense. Every change pushes the bill's full state to everyone watching it.
@Service
@RequiredArgsConstructor
public class TableBillService {

    private static final Logger log = LoggerFactory.getLogger(TableBillService.class);
    private static final int MAX_ITEMS = 100;

    private final TableBillRepository tableBillRepository;
    private final GroupRepository groupRepository;
    private final GroupMemberRepository groupMemberRepository;
    private final ExpenseService expenseService;
    private final NotificationService notificationService;
    private final BillStreamService billStreamService;

    @Transactional
    public BillResponse createBill(String groupId, String userId, CreateBillRequest req) {
        Group group = groupRepository.findById(groupId)
                .orElseThrow(() -> new ResourceNotFoundException("Group not found"));
        List<GroupMember> members = groupMemberRepository.findByGroupId(groupId);
        ValidationUtil.requireMembership(members, userId);
        if (req.items().size() > MAX_ITEMS) {
            throw new BadRequestException("A bill can have at most " + MAX_ITEMS + " items");
        }

        User creator = members.stream().map(GroupMember::getUser)
                .filter(u -> u.getId().equals(userId)).findFirst().orElseThrow();

        TableBill bill = TableBill.builder()
                .group(group)
                .createdBy(creator)
                .title(req.title().trim())
                .extraAmount(req.extraAmount() == null ? BigDecimal.ZERO : req.extraAmount())
                .status(TableBillStatus.OPEN)
                .build();
        for (BillItemInput input : req.items()) {
            addItemTo(bill, input);
        }
        bill = tableBillRepository.save(bill);

        try {
            for (GroupMember m : members) {
                if (!m.getUser().getId().equals(userId)) {
                    notificationService.notify(m.getUser().getId(), NotificationType.BILL_STARTED,
                            creator.getName() + " started a live bill: " + bill.getTitle()
                                    + ". Open the group to claim your items.",
                            groupId);
                }
            }
        } catch (Exception e) {
            log.warn("Failed to send BILL_STARTED notifications for group {}", groupId, e);
        }

        return toResponse(bill, members);
    }

    @Transactional(readOnly = true)
    public List<BillResponse> listOpenBills(String groupId, String userId) {
        List<GroupMember> members = requireGroupMember(groupId, userId);
        return tableBillRepository.findByGroupIdAndStatusOrderByCreatedAtDesc(groupId, TableBillStatus.OPEN).stream()
                .map(b -> toResponse(b, members))
                .toList();
    }

    @Transactional(readOnly = true)
    public BillResponse getBill(String groupId, String billId, String userId) {
        List<GroupMember> members = requireGroupMember(groupId, userId);
        return toResponse(loadBill(groupId, billId), members);
    }

    // Authorizes, then registers the connection. The first event is the bill's current state.
    @Transactional(readOnly = true)
    public SseEmitter subscribe(String groupId, String billId, String userId) {
        return billStreamService.subscribe(billId, getBill(groupId, billId, userId));
    }

    @Transactional
    public BillResponse setClaim(String groupId, String billId, String itemId, String userId, boolean claimed) {
        List<GroupMember> members = requireGroupMember(groupId, userId);
        TableBill bill = loadBill(groupId, billId);
        requireOpen(bill);

        TableBillItem item = bill.getItems().stream()
                .filter(i -> i.getId().equals(itemId))
                .findFirst()
                .orElseThrow(() -> new ResourceNotFoundException("Item not found"));

        boolean alreadyClaimed = item.getClaims().stream().anyMatch(c -> c.getUser().getId().equals(userId));
        if (claimed && !alreadyClaimed) {
            User user = members.stream().map(GroupMember::getUser)
                    .filter(u -> u.getId().equals(userId)).findFirst().orElseThrow();
            item.getClaims().add(TableBillClaim.builder().item(item).user(user).build());
        } else if (!claimed && alreadyClaimed) {
            item.getClaims().removeIf(c -> c.getUser().getId().equals(userId));
        }

        return saveAndPublish(bill, members);
    }

    @Transactional
    public BillResponse addItem(String groupId, String billId, String userId, BillItemInput input) {
        List<GroupMember> members = requireGroupMember(groupId, userId);
        TableBill bill = loadBill(groupId, billId);
        requireOpen(bill);
        requireCreator(bill, userId, "add items to");
        if (bill.getItems().size() >= MAX_ITEMS) {
            throw new BadRequestException("A bill can have at most " + MAX_ITEMS + " items");
        }

        addItemTo(bill, input);
        return saveAndPublish(bill, members);
    }

    @Transactional
    public BillResponse removeItem(String groupId, String billId, String itemId, String userId) {
        List<GroupMember> members = requireGroupMember(groupId, userId);
        TableBill bill = loadBill(groupId, billId);
        requireOpen(bill);
        requireCreator(bill, userId, "remove items from");

        if (bill.getItems().size() <= 1) {
            throw new BadRequestException("A bill needs at least one item. Cancel it instead.");
        }
        boolean removed = bill.getItems().removeIf(i -> i.getId().equals(itemId));
        if (!removed) throw new ResourceNotFoundException("Item not found");

        // Keep positions contiguous so a later addItem still sorts last.
        for (int i = 0; i < bill.getItems().size(); i++) {
            bill.getItems().get(i).setPosition(i);
        }
        return saveAndPublish(bill, members);
    }

    @Transactional
    public BillResponse cancel(String groupId, String billId, String userId) {
        List<GroupMember> members = requireGroupMember(groupId, userId);
        TableBill bill = loadBill(groupId, billId);
        requireOpen(bill);
        requireCreator(bill, userId, "cancel");

        bill.setStatus(TableBillStatus.CANCELLED);
        return saveAndPublish(bill, members);
    }

    // Turns the claims into a real expense paid by the creator, split EXACTLY as claimed.
    @Transactional
    public BillResponse finalizeBill(String groupId, String billId, String userId) {
        List<GroupMember> members = requireGroupMember(groupId, userId);
        TableBill bill = loadBill(groupId, billId);
        requireOpen(bill);
        requireCreator(bill, userId, "finalize");

        long unclaimed = bill.getItems().stream().filter(i -> i.getClaims().isEmpty()).count();
        if (unclaimed > 0) {
            throw new BadRequestException(unclaimed + (unclaimed == 1 ? " item hasn't" : " items haven't")
                    + " been claimed yet");
        }

        Map<String, Long> shareCents = computeShareCents(bill, members);
        long totalCents = shareCents.values().stream().mapToLong(Long::longValue).sum();
        List<ExpenseShareInput> shares = shareCents.entrySet().stream()
                .map(e -> new ExpenseShareInput(e.getKey(), ItemizedSplitCalculator.fromCents(e.getValue())))
                .toList();

        var expense = expenseService.createExpense(groupId, userId, new CreateExpenseRequest(
                bill.getTitle(),
                ItemizedSplitCalculator.fromCents(totalCents),
                SplitType.EXACT,
                ExpenseCategory.FOOD,
                new ArrayList<>(shareCents.keySet()),
                shares));

        bill.setStatus(TableBillStatus.FINALIZED);
        bill.setExpenseId(expense.id());
        return saveAndPublish(bill, members);
    }

    // --- helpers ---

    private List<GroupMember> requireGroupMember(String groupId, String userId) {
        groupRepository.findById(groupId).orElseThrow(() -> new ResourceNotFoundException("Group not found"));
        List<GroupMember> members = groupMemberRepository.findByGroupId(groupId);
        ValidationUtil.requireMembership(members, userId);
        return members;
    }

    private TableBill loadBill(String groupId, String billId) {
        TableBill bill = tableBillRepository.findById(billId)
                .orElseThrow(() -> new ResourceNotFoundException("Bill not found"));
        // A bill id from another group is "not found", not "forbidden", so ids can't be probed.
        if (!bill.getGroup().getId().equals(groupId)) {
            throw new ResourceNotFoundException("Bill not found");
        }
        return bill;
    }

    private void requireOpen(TableBill bill) {
        if (bill.getStatus() != TableBillStatus.OPEN) {
            throw new BadRequestException("This bill is already " + bill.getStatus().name().toLowerCase());
        }
    }

    private void requireCreator(TableBill bill, String userId, String action) {
        if (!bill.getCreatedBy().getId().equals(userId)) {
            throw new ForbiddenException("Only the person who started this bill can " + action + " it");
        }
    }

    private void addItemTo(TableBill bill, BillItemInput input) {
        bill.getItems().add(TableBillItem.builder()
                .bill(bill)
                .label(input.label().trim())
                .price(input.price())
                .position(bill.getItems().size())
                .build());
    }

    private BillResponse saveAndPublish(TableBill bill, List<GroupMember> members) {
        bill = tableBillRepository.save(bill);
        BillResponse response = toResponse(bill, members);
        publishAfterCommit(bill.getId(), response);
        return response;
    }

    // Built inside the transaction (lazy associations still load), pushed only once it commits,
    // so no client ever sees a state that then rolls back.
    private void publishAfterCommit(String billId, BillResponse snapshot) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    billStreamService.publish(billId, snapshot);
                }
            });
        } else {
            billStreamService.publish(billId, snapshot);
        }
    }

    private Map<String, Long> computeShareCents(TableBill bill, List<GroupMember> members) {
        List<String> memberOrder = members.stream().map(m -> m.getUser().getId()).toList();
        List<ItemizedSplitCalculator.Item> items = bill.getItems().stream()
                .map(i -> new ItemizedSplitCalculator.Item(
                        i.getPrice(),
                        i.getClaims().stream().map(c -> c.getUser().getId()).toList()))
                .toList();
        return ItemizedSplitCalculator.computeShareCents(items, bill.getExtraAmount(), memberOrder);
    }

    private BillResponse toResponse(TableBill bill, List<GroupMember> members) {
        Map<String, String> namesById = members.stream()
                .collect(Collectors.toMap(m -> m.getUser().getId(), m -> m.getUser().getName(), (a, b) -> a));

        List<BillItemResponse> items = bill.getItems().stream()
                .map(i -> new BillItemResponse(
                        i.getId(),
                        i.getLabel(),
                        i.getPrice(),
                        i.getClaims().stream()
                                .map(c -> new BillClaimant(c.getUser().getId(), c.getUser().getName()))
                                .toList()))
                .toList();

        BigDecimal itemsTotal = bill.getItems().stream()
                .map(TableBillItem::getPrice)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        int unclaimed = (int) bill.getItems().stream().filter(i -> i.getClaims().isEmpty()).count();

        List<BillShareResponse> shares = computeShareCents(bill, members).entrySet().stream()
                .map(e -> new BillShareResponse(e.getKey(), namesById.getOrDefault(e.getKey(), "Unknown"),
                        ItemizedSplitCalculator.fromCents(e.getValue())))
                .toList();

        return new BillResponse(
                bill.getId(),
                bill.getGroup().getId(),
                bill.getTitle(),
                bill.getStatus(),
                bill.getCreatedBy().getId(),
                bill.getCreatedBy().getName(),
                bill.getExtraAmount(),
                itemsTotal,
                itemsTotal.add(bill.getExtraAmount()),
                unclaimed,
                bill.getExpenseId(),
                bill.getCreatedAt(),
                items,
                shares);
    }
}
