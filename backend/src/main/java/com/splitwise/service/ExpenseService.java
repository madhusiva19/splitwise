package com.splitwise.service;

import com.splitwise.dto.ExpenseDtos.*;
import com.splitwise.entity.Expense;
import com.splitwise.entity.ExpenseCategory;
import com.splitwise.entity.ExpenseHistoryAction;
import com.splitwise.entity.ExpenseShare;
import com.splitwise.entity.Group;
import com.splitwise.entity.GroupMember;
import com.splitwise.entity.NotificationType;
import com.splitwise.entity.Settlement;
import com.splitwise.entity.ShareStatus;
import com.splitwise.entity.SplitType;
import com.splitwise.entity.User;
import com.splitwise.exception.BadRequestException;
import com.splitwise.exception.ForbiddenException;
import com.splitwise.exception.ResourceNotFoundException;
import com.splitwise.repository.ExpenseReceiptRepository;
import com.splitwise.repository.ExpenseRepository;
import com.splitwise.repository.ExpenseShareRepository;
import com.splitwise.repository.GroupMemberRepository;
import com.splitwise.repository.GroupRepository;
import com.splitwise.repository.SettlementRepository;
import com.splitwise.repository.UserRepository;
import com.splitwise.util.ValidationUtil;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class ExpenseService {

    private static final Logger log = LoggerFactory.getLogger(ExpenseService.class);
    private static final BigDecimal EPSILON = new BigDecimal("0.01");

    private final ExpenseRepository expenseRepository;
    private final ExpenseShareRepository expenseShareRepository;
    private final GroupRepository groupRepository;
    private final GroupMemberRepository groupMemberRepository;
    private final UserRepository userRepository;
    private final SettlementRepository settlementRepository;
    private final NotificationService notificationService;
    private final ExpenseReceiptRepository expenseReceiptRepository;
    private final ExpenseHistoryService expenseHistoryService;

    @Transactional
    public ExpenseResponse createExpense(String groupId, String payerUserId, CreateExpenseRequest req) {
        Group group = groupRepository.findById(groupId)
                .orElseThrow(() -> new ResourceNotFoundException("Group not found"));
        List<GroupMember> members = groupMemberRepository.findByGroupId(groupId);
        ValidationUtil.requireMembership(members, payerUserId);

        Map<String, User> memberUsersById = members.stream()
                .collect(Collectors.toMap(m -> m.getUser().getId(), GroupMember::getUser));
        Map<String, BigDecimal> weightsById = members.stream()
                .collect(Collectors.toMap(m -> m.getUser().getId(), GroupMember::getWeight));

        for (String participantId : req.participantUserIds()) {
            if (!memberUsersById.containsKey(participantId)) {
                throw new BadRequestException("User " + participantId + " is not a member of this group");
            }
        }
        if (req.shares() != null) {
            for (ExpenseShareInput share : req.shares()) {
                if (!memberUsersById.containsKey(share.userId())) {
                    throw new BadRequestException("User " + share.userId() + " is not a member of this group");
                }
            }
        }

        Expense expense = Expense.builder()
                .group(group)
                .paidBy(memberUsersById.get(payerUserId))
                .description(req.description())
                .amount(req.amount())
                .splitType(req.splitType())
                .category(req.category() != null ? req.category() : ExpenseCategory.OTHER)
                .build();

        List<ExpenseShare> shares = switch (req.splitType()) {
            case EQUAL -> buildEqualShares(expense, req.amount(), req.participantUserIds(), memberUsersById);
            case EXACT -> buildExactShares(expense, req.amount(), req.shares(), memberUsersById);
            case PERCENTAGE -> buildPercentageShares(expense, req.amount(), req.shares(), memberUsersById);
            case WEIGHTED -> buildWeightedShares(expense, req.amount(), req.participantUserIds(), memberUsersById, weightsById);
        };
        confirmPayersOwnShare(shares, payerUserId);
        expense.setShares(shares);

        expense = expenseRepository.save(expense);

        expenseHistoryService.record(expense, memberUsersById.get(payerUserId), ExpenseHistoryAction.CREATED,
                "Created for " + group.getCurrency().getSymbol() + req.amount().toPlainString()
                        + " (" + req.splitType().name().toLowerCase() + " split, "
                        + expense.getShares().size() + (expense.getShares().size() == 1 ? " person)" : " people)"));

        String payerName = memberUsersById.get(payerUserId).getName();
        try {
            for (ExpenseShare share : expense.getShares()) {
                String participantId = share.getUser().getId();
                if (!participantId.equals(payerUserId)) {
                    notificationService.notify(participantId, NotificationType.EXPENSE_ADDED,
                            payerName + " added an expense: " + req.description() + " ("
                                    + group.getCurrency().getSymbol() + req.amount() + ")",
                            groupId);
                }
            }
        } catch (Exception e) {
            log.warn("Failed to send EXPENSE_ADDED notifications for expense in group {}", groupId, e);
        }

        return toExpenseResponse(expense);
    }

    @Transactional
    public ExpenseResponse updateExpense(String groupId, String expenseId, String requesterUserId, UpdateExpenseRequest req) {
        groupRepository.findById(groupId)
                .orElseThrow(() -> new ResourceNotFoundException("Group not found"));
        Expense expense = expenseRepository.findById(expenseId)
                .orElseThrow(() -> new ResourceNotFoundException("Expense not found"));
        if (expense.getDeletedAt() != null || !expense.getGroup().getId().equals(groupId)) {
            throw new ResourceNotFoundException("Expense not found");
        }
        List<GroupMember> members = groupMemberRepository.findByGroupId(groupId);
        ValidationUtil.requireMembership(members, requesterUserId);
        if (!expense.getPaidBy().getId().equals(requesterUserId)) {
            throw new ForbiddenException("Only the person who paid can edit this expense");
        }

        Map<String, User> memberUsersById = members.stream()
                .collect(Collectors.toMap(m -> m.getUser().getId(), GroupMember::getUser));
        Map<String, BigDecimal> weightsById = members.stream()
                .collect(Collectors.toMap(m -> m.getUser().getId(), GroupMember::getWeight));

        for (String participantId : req.participantUserIds()) {
            if (!memberUsersById.containsKey(participantId)) {
                throw new BadRequestException("User " + participantId + " is not a member of this group");
            }
        }
        if (req.shares() != null) {
            for (ExpenseShareInput share : req.shares()) {
                if (!memberUsersById.containsKey(share.userId())) {
                    throw new BadRequestException("User " + share.userId() + " is not a member of this group");
                }
            }
        }

        ExpenseSnapshot before = snapshot(expense);

        expense.setDescription(req.description());
        expense.setAmount(req.amount());
        expense.setSplitType(req.splitType());
        expense.setCategory(req.category() != null ? req.category() : ExpenseCategory.OTHER);

        if (req.paidByUserId() != null) {
            User newPayer = memberUsersById.get(req.paidByUserId());
            if (newPayer == null) {
                throw new BadRequestException("User " + req.paidByUserId() + " is not a member of this group");
            }
            expense.setPaidBy(newPayer);
        }

        List<ExpenseShare> newShares = switch (req.splitType()) {
            case EQUAL -> buildEqualShares(expense, req.amount(), req.participantUserIds(), memberUsersById);
            case EXACT -> buildExactShares(expense, req.amount(), req.shares(), memberUsersById);
            case PERCENTAGE -> buildPercentageShares(expense, req.amount(), req.shares(), memberUsersById);
            case WEIGHTED -> buildWeightedShares(expense, req.amount(), req.participantUserIds(), memberUsersById, weightsById);
        };
        confirmPayersOwnShare(newShares, expense.getPaidBy().getId());
        // Mutate the managed collection in place rather than reassigning it, so Hibernate's
        // orphanRemoval actually deletes the shares that are no longer present.
        expense.getShares().clear();
        expense.getShares().addAll(newShares);

        expense = expenseRepository.save(expense);
        expenseHistoryService.record(expense, memberUsersById.get(requesterUserId), ExpenseHistoryAction.EDITED,
                describeChanges(before, snapshot(expense), expense.getGroup().getCurrency().getSymbol()));
        return toExpenseResponse(expense);
    }

    @Transactional
    public void deleteExpense(String groupId, String expenseId, String requesterUserId) {
        groupRepository.findById(groupId)
                .orElseThrow(() -> new ResourceNotFoundException("Group not found"));
        Expense expense = expenseRepository.findById(expenseId)
                .orElseThrow(() -> new ResourceNotFoundException("Expense not found"));
        if (expense.getDeletedAt() != null || !expense.getGroup().getId().equals(groupId)) {
            throw new ResourceNotFoundException("Expense not found");
        }
        List<GroupMember> members = groupMemberRepository.findByGroupId(groupId);
        ValidationUtil.requireMembership(members, requesterUserId);
        if (!expense.getPaidBy().getId().equals(requesterUserId)) {
            throw new ForbiddenException("Only the person who paid can delete this expense");
        }

        // Soft delete: hidden from balances and lists, but restorable. Its receipt is kept too.
        User actor = members.stream().map(GroupMember::getUser)
                .filter(u -> u.getId().equals(requesterUserId)).findFirst().orElseThrow();
        expense.setDeletedAt(java.time.Instant.now());
        expense.setDeletedBy(actor);
        expenseRepository.save(expense);
        expenseHistoryService.record(expense, actor, ExpenseHistoryAction.DELETED,
                "Deleted (" + expense.getGroup().getCurrency().getSymbol() + expense.getAmount().toPlainString() + ")");
    }

    @Transactional(readOnly = true)
    public List<ExpenseResponse> listGroupExpenses(String groupId, String requesterUserId) {
        groupRepository.findById(groupId)
                .orElseThrow(() -> new ResourceNotFoundException("Group not found"));
        List<GroupMember> members = groupMemberRepository.findByGroupId(groupId);
        ValidationUtil.requireMembership(members, requesterUserId);

        List<Expense> expenses = expenseRepository.findByGroupId(groupId);
        Set<String> withReceipts = expenseReceiptRepository.findExpenseIdsWithReceipt(
                expenses.stream().map(Expense::getId).toList());

        return expenses.stream()
                .sorted(Comparator.comparing(Expense::getCreatedAt).reversed())
                .map(e -> toExpenseResponse(e, withReceipts.contains(e.getId())))
                .toList();
    }

    @Transactional(readOnly = true)
    public List<CategoryBreakdown> getCategoryBreakdown(String groupId, String requesterUserId) {
        groupRepository.findById(groupId)
                .orElseThrow(() -> new ResourceNotFoundException("Group not found"));
        List<GroupMember> members = groupMemberRepository.findByGroupId(groupId);
        ValidationUtil.requireMembership(members, requesterUserId);

        Map<ExpenseCategory, List<Expense>> byCategory = expenseRepository.findByGroupId(groupId).stream()
                .collect(Collectors.groupingBy(Expense::getCategory));

        return byCategory.entrySet().stream()
                .map(e -> new CategoryBreakdown(
                        e.getKey(),
                        e.getValue().stream().map(Expense::getAmount).reduce(BigDecimal.ZERO, BigDecimal::add),
                        e.getValue().size()
                ))
                .sorted(Comparator.comparing(CategoryBreakdown::totalAmount).reversed())
                .toList();
    }

    // Six months of totals for the trend line, plus a this-month-vs-last-month comparison per
    // category so the frontend can call out "up 40% on Food this month" style insights. Bucketed
    // by UTC calendar month — there's no per-group timezone concept anywhere else in the app.
    @Transactional(readOnly = true)
    public SpendingTrendResponse getSpendingTrend(String groupId, String requesterUserId) {
        groupRepository.findById(groupId)
                .orElseThrow(() -> new ResourceNotFoundException("Group not found"));
        List<GroupMember> members = groupMemberRepository.findByGroupId(groupId);
        ValidationUtil.requireMembership(members, requesterUserId);

        List<Expense> expenses = expenseRepository.findByGroupId(groupId);

        YearMonth currentMonth = YearMonth.now(ZoneOffset.UTC);
        Map<YearMonth, BigDecimal> totalsByMonth = expenses.stream()
                .collect(Collectors.groupingBy(
                        e -> YearMonth.from(e.getCreatedAt().atZone(ZoneOffset.UTC)),
                        Collectors.reducing(BigDecimal.ZERO, Expense::getAmount, BigDecimal::add)));

        List<MonthlySpendPoint> monthlyTotals = new ArrayList<>();
        for (int i = 5; i >= 0; i--) {
            YearMonth month = currentMonth.minusMonths(i);
            monthlyTotals.add(new MonthlySpendPoint(month.toString(), totalsByMonth.getOrDefault(month, BigDecimal.ZERO)));
        }

        YearMonth previousMonth = currentMonth.minusMonths(1);
        Map<ExpenseCategory, BigDecimal> currentByCategory = sumByCategoryForMonth(expenses, currentMonth);
        Map<ExpenseCategory, BigDecimal> previousByCategory = sumByCategoryForMonth(expenses, previousMonth);

        Set<ExpenseCategory> categories = new LinkedHashSet<>();
        categories.addAll(currentByCategory.keySet());
        categories.addAll(previousByCategory.keySet());

        List<CategoryTrend> categoryTrends = categories.stream()
                .map(cat -> {
                    BigDecimal current = currentByCategory.getOrDefault(cat, BigDecimal.ZERO);
                    BigDecimal previous = previousByCategory.getOrDefault(cat, BigDecimal.ZERO);
                    return new CategoryTrend(cat, current, previous, percentChange(current, previous));
                })
                .sorted(Comparator.comparing(CategoryTrend::currentMonthAmount).reversed())
                .toList();

        return new SpendingTrendResponse(monthlyTotals, categoryTrends);
    }

    private Map<ExpenseCategory, BigDecimal> sumByCategoryForMonth(List<Expense> expenses, YearMonth month) {
        return expenses.stream()
                .filter(e -> YearMonth.from(e.getCreatedAt().atZone(ZoneOffset.UTC)).equals(month))
                .collect(Collectors.groupingBy(Expense::getCategory,
                        Collectors.reducing(BigDecimal.ZERO, Expense::getAmount, BigDecimal::add)));
    }

    private Double percentChange(BigDecimal current, BigDecimal previous) {
        if (previous.compareTo(BigDecimal.ZERO) == 0) {
            return current.compareTo(BigDecimal.ZERO) == 0 ? 0.0 : null;
        }
        return current.subtract(previous)
                .divide(previous, 4, RoundingMode.HALF_UP)
                .multiply(BigDecimal.valueOf(100))
                .doubleValue();
    }

    @Transactional(readOnly = true)
    public List<BalanceResponse> getGroupBalances(String groupId, String requesterUserId) {
        groupRepository.findById(groupId)
                .orElseThrow(() -> new ResourceNotFoundException("Group not found"));
        List<GroupMember> members = groupMemberRepository.findByGroupId(groupId);
        ValidationUtil.requireMembership(members, requesterUserId);
        return computeBalances(groupId, members);
    }

    // No requester to check membership for — used by trusted internal callers (the settle-up
    // digest scheduler) that already iterate every group directly, not a specific user's view.
    @Transactional(readOnly = true)
    public List<BalanceResponse> getGroupBalances(String groupId) {
        groupRepository.findById(groupId)
                .orElseThrow(() -> new ResourceNotFoundException("Group not found"));
        List<GroupMember> members = groupMemberRepository.findByGroupId(groupId);
        return computeBalances(groupId, members);
    }

    // ---- edit history ----

    private record ExpenseSnapshot(String description, BigDecimal amount, SplitType splitType,
                                   ExpenseCategory category, String paidById, String paidByName,
                                   Map<String, BigDecimal> sharesByUser, Map<String, String> namesByUser) {}

    private ExpenseSnapshot snapshot(Expense expense) {
        Map<String, BigDecimal> shares = new java.util.LinkedHashMap<>();
        Map<String, String> names = new java.util.LinkedHashMap<>();
        for (ExpenseShare s : expense.getShares()) {
            shares.put(s.getUser().getId(), s.getShareAmount());
            names.put(s.getUser().getId(), s.getUser().getName());
        }
        return new ExpenseSnapshot(expense.getDescription(), expense.getAmount(), expense.getSplitType(),
                expense.getCategory(), expense.getPaidBy().getId(), expense.getPaidBy().getName(), shares, names);
    }

    // A plain-words list of what an edit changed, e.g. "Amount Rs.40.00 to Rs.45.00; Added Bob".
    private String describeChanges(ExpenseSnapshot before, ExpenseSnapshot after, String symbol) {
        List<String> parts = new ArrayList<>();
        if (!before.description().equals(after.description())) {
            parts.add("Description \"" + before.description() + "\" to \"" + after.description() + "\"");
        }
        if (before.amount().compareTo(after.amount()) != 0) {
            parts.add("Amount " + symbol + before.amount().toPlainString() + " to " + symbol + after.amount().toPlainString());
        }
        if (before.splitType() != after.splitType()) {
            parts.add("Split " + before.splitType().name().toLowerCase() + " to " + after.splitType().name().toLowerCase());
        }
        if (before.category() != after.category()) {
            parts.add("Category " + before.category().name().toLowerCase() + " to " + after.category().name().toLowerCase());
        }
        if (!before.paidById().equals(after.paidById())) {
            parts.add("Paid by " + before.paidByName() + " to " + after.paidByName());
        }

        List<String> added = after.namesByUser().entrySet().stream()
                .filter(e -> !before.sharesByUser().containsKey(e.getKey())).map(Map.Entry::getValue).toList();
        List<String> removed = before.namesByUser().entrySet().stream()
                .filter(e -> !after.sharesByUser().containsKey(e.getKey())).map(Map.Entry::getValue).toList();
        if (!added.isEmpty()) parts.add("Added " + String.join(", ", added));
        if (!removed.isEmpty()) parts.add("Removed " + String.join(", ", removed));

        boolean sharesChanged = after.sharesByUser().entrySet().stream()
                .anyMatch(e -> before.sharesByUser().containsKey(e.getKey())
                        && before.sharesByUser().get(e.getKey()).compareTo(e.getValue()) != 0);
        if (sharesChanged) parts.add("Shares changed");

        return parts.isEmpty() ? "Saved with no changes" : String.join("; ", parts);
    }

    @Transactional(readOnly = true)
    public List<ExpenseHistoryResponse> getExpenseHistory(String groupId, String expenseId, String requesterUserId) {
        groupRepository.findById(groupId)
                .orElseThrow(() -> new ResourceNotFoundException("Group not found"));
        Expense expense = expenseRepository.findById(expenseId)
                .orElseThrow(() -> new ResourceNotFoundException("Expense not found"));
        if (!expense.getGroup().getId().equals(groupId)) {
            throw new ResourceNotFoundException("Expense not found");
        }
        ValidationUtil.requireMembership(groupMemberRepository.findByGroupId(groupId), requesterUserId);
        return expenseHistoryService.list(expenseId);
    }

    @Transactional(readOnly = true)
    public List<DeletedExpenseResponse> listDeletedExpenses(String groupId, String requesterUserId) {
        groupRepository.findById(groupId)
                .orElseThrow(() -> new ResourceNotFoundException("Group not found"));
        ValidationUtil.requireMembership(groupMemberRepository.findByGroupId(groupId), requesterUserId);
        return expenseRepository.findDeletedByGroupId(groupId).stream()
                .map(e -> new DeletedExpenseResponse(
                        toExpenseResponse(e),
                        e.getDeletedBy() != null ? e.getDeletedBy().getName() : "Someone",
                        e.getDeletedAt()))
                .toList();
    }

    // Undo a delete. The expense comes back exactly as it was, including everyone's confirmations.
    @Transactional
    public ExpenseResponse restoreExpense(String groupId, String expenseId, String requesterUserId) {
        groupRepository.findById(groupId)
                .orElseThrow(() -> new ResourceNotFoundException("Group not found"));
        Expense expense = expenseRepository.findById(expenseId)
                .orElseThrow(() -> new ResourceNotFoundException("Expense not found"));
        if (!expense.getGroup().getId().equals(groupId)) {
            throw new ResourceNotFoundException("Expense not found");
        }
        List<GroupMember> members = groupMemberRepository.findByGroupId(groupId);
        ValidationUtil.requireMembership(members, requesterUserId);
        if (expense.getDeletedAt() == null) {
            throw new BadRequestException("This expense isn't deleted");
        }
        if (!expense.getPaidBy().getId().equals(requesterUserId)) {
            throw new ForbiddenException("Only the person who paid can restore this expense");
        }

        expense.setDeletedAt(null);
        expense.setDeletedBy(null);
        expense = expenseRepository.save(expense);

        User actor = members.stream().map(GroupMember::getUser)
                .filter(u -> u.getId().equals(requesterUserId)).findFirst().orElseThrow();
        expenseHistoryService.record(expense, actor, ExpenseHistoryAction.RESTORED,
                "Restored (" + expense.getGroup().getCurrency().getSymbol() + expense.getAmount().toPlainString() + ")");
        return toExpenseResponse(expense);
    }

    // A disputed share is left out of the balances (on both sides, so they still add up to zero)
    // until the payer edits or deletes the expense; it is reported separately as disputedAmount.
    private List<BalanceResponse> computeBalances(String groupId, List<GroupMember> members) {
        List<ExpenseShare> allShares = expenseShareRepository.findByExpense_Group_Id(groupId);
        List<ExpenseShare> disputed = allShares.stream()
                .filter(s -> s.getStatus() == ShareStatus.DISPUTED)
                .toList();

        Map<String, BigDecimal> paidByUser = new java.util.HashMap<>(expenseRepository.findByGroupId(groupId).stream()
                .collect(Collectors.groupingBy(e -> e.getPaidBy().getId(),
                        Collectors.reducing(BigDecimal.ZERO, Expense::getAmount, BigDecimal::add))));
        Map<String, BigDecimal> disputedByUser = new java.util.HashMap<>();
        for (ExpenseShare s : disputed) {
            String payerId = s.getExpense().getPaidBy().getId();
            paidByUser.merge(payerId, s.getShareAmount().negate(), BigDecimal::add);
            disputedByUser.merge(payerId, s.getShareAmount(), BigDecimal::add);
            disputedByUser.merge(s.getUser().getId(), s.getShareAmount(), BigDecimal::add);
        }

        Map<String, BigDecimal> owedByUser = allShares.stream()
                .filter(s -> s.getStatus() != ShareStatus.DISPUTED)
                .collect(Collectors.groupingBy(s -> s.getUser().getId(),
                        Collectors.reducing(BigDecimal.ZERO, ExpenseShare::getShareAmount, BigDecimal::add)));

        List<Settlement> settlements = settlementRepository.findByGroupId(groupId);
        Map<String, BigDecimal> settledPaidByUser = settlements.stream()
                .collect(Collectors.groupingBy(s -> s.getFromUser().getId(),
                        Collectors.reducing(BigDecimal.ZERO, Settlement::getAmount, BigDecimal::add)));
        Map<String, BigDecimal> settledReceivedByUser = settlements.stream()
                .collect(Collectors.groupingBy(s -> s.getToUser().getId(),
                        Collectors.reducing(BigDecimal.ZERO, Settlement::getAmount, BigDecimal::add)));

        return members.stream()
                .map(m -> {
                    String userId = m.getUser().getId();
                    BigDecimal paid = paidByUser.getOrDefault(userId, BigDecimal.ZERO);
                    BigDecimal owed = owedByUser.getOrDefault(userId, BigDecimal.ZERO);
                    BigDecimal settledReceived = settledReceivedByUser.getOrDefault(userId, BigDecimal.ZERO);
                    BigDecimal settledPaid = settledPaidByUser.getOrDefault(userId, BigDecimal.ZERO);
                    BigDecimal netBalance = paid.subtract(owed).subtract(settledReceived).add(settledPaid);
                    return new BalanceResponse(userId, m.getUser().getName(), netBalance,
                            disputedByUser.getOrDefault(userId, BigDecimal.ZERO));
                })
                .toList();
    }

    private void confirmPayersOwnShare(List<ExpenseShare> shares, String payerUserId) {
        shares.stream()
                .filter(s -> s.getUser().getId().equals(payerUserId))
                .forEach(s -> s.setStatus(ShareStatus.CONFIRMED));
    }

    // A participant confirms their share or disputes it (with a reason). The payer is told about
    // disputes. Editing the expense resets everyone to PENDING, since the numbers may have changed.
    @Transactional
    public ExpenseResponse respondToExpense(String groupId, String expenseId, String userId, RespondToExpenseRequest req) {
        groupRepository.findById(groupId)
                .orElseThrow(() -> new ResourceNotFoundException("Group not found"));
        Expense expense = expenseRepository.findById(expenseId)
                .orElseThrow(() -> new ResourceNotFoundException("Expense not found"));
        if (expense.getDeletedAt() != null || !expense.getGroup().getId().equals(groupId)) {
            throw new ResourceNotFoundException("Expense not found");
        }
        ValidationUtil.requireMembership(groupMemberRepository.findByGroupId(groupId), userId);

        if (req.status() == ShareStatus.PENDING) {
            throw new BadRequestException("Choose to confirm or dispute this expense");
        }
        if (expense.getPaidBy().getId().equals(userId)) {
            throw new BadRequestException("You paid for this expense, so there is nothing for you to confirm");
        }
        ExpenseShare share = expense.getShares().stream()
                .filter(s -> s.getUser().getId().equals(userId))
                .findFirst()
                .orElseThrow(() -> new BadRequestException("You're not part of this expense"));

        String reason = req.reason() == null ? null : req.reason().trim();
        if (req.status() == ShareStatus.DISPUTED && (reason == null || reason.isEmpty())) {
            throw new BadRequestException("Say what looks wrong so the payer can fix it");
        }

        share.setStatus(req.status());
        share.setDisputeReason(req.status() == ShareStatus.DISPUTED ? reason : null);
        share.setRespondedAt(java.time.Instant.now());
        expense = expenseRepository.save(expense);

        if (req.status() == ShareStatus.DISPUTED) {
            try {
                notificationService.notify(expense.getPaidBy().getId(), NotificationType.EXPENSE_DISPUTED,
                        share.getUser().getName() + " disputed \"" + expense.getDescription() + "\": " + reason,
                        groupId);
            } catch (Exception e) {
                log.warn("Failed to send EXPENSE_DISPUTED notification for expense {}", expenseId, e);
            }
        }
        return toExpenseResponse(expense);
    }

    @Transactional
    public SettlementResponse recordSettlement(String groupId, String fromUserId, RecordSettlementRequest req) {
        Group group = groupRepository.findById(groupId)
                .orElseThrow(() -> new ResourceNotFoundException("Group not found"));
        List<GroupMember> members = groupMemberRepository.findByGroupId(groupId);
        ValidationUtil.requireMembership(members, fromUserId);
        ValidationUtil.requireMembership(members, req.toUserId());

        if (fromUserId.equals(req.toUserId())) {
            throw new BadRequestException("You can't record a settlement paying yourself");
        }

        // A payment can't be more than the payer owes, nor more than the receiver is owed.
        // (Disputed shares are left out of the balances, so they can't be paid until resolved.)
        Map<String, BigDecimal> netByUser = computeBalances(groupId, members).stream()
                .collect(Collectors.toMap(BalanceResponse::userId, BalanceResponse::netBalance));
        BigDecimal payerOwes = netByUser.getOrDefault(fromUserId, BigDecimal.ZERO).negate();
        BigDecimal receiverIsOwed = netByUser.getOrDefault(req.toUserId(), BigDecimal.ZERO);
        String symbol = group.getCurrency() != null ? group.getCurrency().getSymbol() : "";
        if (payerOwes.signum() <= 0) {
            throw new BadRequestException("You don't owe anything in this group right now");
        }
        if (receiverIsOwed.signum() <= 0) {
            throw new BadRequestException("That member isn't owed anything right now");
        }
        BigDecimal limit = payerOwes.min(receiverIsOwed);
        if (req.amount().compareTo(limit) > 0) {
            throw new BadRequestException(String.format(
                    "That's more than can be paid here. The most you can record to this member is %s%s",
                    symbol, limit.setScale(2, java.math.RoundingMode.HALF_UP).toPlainString()));
        }

        Map<String, User> memberUsersById = members.stream()
                .collect(Collectors.toMap(m -> m.getUser().getId(), GroupMember::getUser));

        Settlement settlement = Settlement.builder()
                .group(group)
                .fromUser(memberUsersById.get(fromUserId))
                .toUser(memberUsersById.get(req.toUserId()))
                .amount(req.amount())
                .build();

        settlement = settlementRepository.save(settlement);

        try {
            String fromUserName = memberUsersById.get(fromUserId).getName();
            notificationService.notify(req.toUserId(), NotificationType.SETTLEMENT_RECORDED,
                    fromUserName + " paid you " + group.getCurrency().getSymbol() + req.amount(), groupId);
        } catch (Exception e) {
            log.warn("Failed to send SETTLEMENT_RECORDED notification for group {}", groupId, e);
        }

        return toSettlementResponse(settlement);
    }

    // Lets the creditor nudge the debtor from the Settle Up tab — recordSettlement can only be
    // called by the person paying, so without this the person owed money had no action available.
    @Transactional
    public void sendSettlementReminder(String groupId, String requesterUserId, RemindSettlementRequest req) {
        Group group = groupRepository.findById(groupId)
                .orElseThrow(() -> new ResourceNotFoundException("Group not found"));
        List<GroupMember> members = groupMemberRepository.findByGroupId(groupId);
        ValidationUtil.requireMembership(members, requesterUserId);
        ValidationUtil.requireMembership(members, req.toUserId());

        if (requesterUserId.equals(req.toUserId())) {
            throw new BadRequestException("You can't remind yourself");
        }

        Map<String, User> memberUsersById = members.stream()
                .collect(Collectors.toMap(m -> m.getUser().getId(), GroupMember::getUser));
        String requesterName = memberUsersById.get(requesterUserId).getName();

        notificationService.notify(req.toUserId(), NotificationType.PAYMENT_REMINDER,
                requesterName + " reminded you to pay them " + group.getCurrency().getSymbol() + req.amount(), groupId);
    }

    @Transactional(readOnly = true)
    public List<SettlementResponse> listSettlements(String groupId, String requesterUserId) {
        groupRepository.findById(groupId)
                .orElseThrow(() -> new ResourceNotFoundException("Group not found"));
        List<GroupMember> members = groupMemberRepository.findByGroupId(groupId);
        ValidationUtil.requireMembership(members, requesterUserId);

        return settlementRepository.findByGroupId(groupId).stream()
                .sorted(Comparator.comparing(Settlement::getSettledAt).reversed())
                .map(this::toSettlementResponse)
                .toList();
    }

    // Greedy debt simplification: each settlement fully clears at least one party's balance
    // (the smaller of the matched creditor/debtor amounts), so the whole group is settled in
    // at most (members - 1) transactions instead of every debtor paying every creditor directly.
    @Transactional(readOnly = true)
    public List<SettlementSuggestion> suggestSettlements(String groupId, String requesterUserId) {
        groupRepository.findById(groupId)
                .orElseThrow(() -> new ResourceNotFoundException("Group not found"));
        List<GroupMember> members = groupMemberRepository.findByGroupId(groupId);
        ValidationUtil.requireMembership(members, requesterUserId);

        List<BalanceResponse> balances = getGroupBalances(groupId, requesterUserId);

        PriorityQueue<BalanceResponse> creditors = new PriorityQueue<>(
                Comparator.comparing(BalanceResponse::netBalance).reversed());
        PriorityQueue<BalanceResponse> debtors = new PriorityQueue<>(
                Comparator.comparing((BalanceResponse b) -> b.netBalance().abs()).reversed());

        for (BalanceResponse b : balances) {
            if (b.netBalance().compareTo(EPSILON) > 0) {
                creditors.add(b);
            } else if (b.netBalance().negate().compareTo(EPSILON) > 0) {
                debtors.add(b);
            }
        }

        List<SettlementSuggestion> suggestions = new ArrayList<>();
        while (!creditors.isEmpty() && !debtors.isEmpty()) {
            BalanceResponse creditor = creditors.poll();
            BalanceResponse debtor = debtors.poll();

            BigDecimal creditorAmount = creditor.netBalance();
            BigDecimal debtorAmount = debtor.netBalance().abs();
            BigDecimal settleAmount = creditorAmount.min(debtorAmount);

            suggestions.add(new SettlementSuggestion(
                    debtor.userId(), debtor.userName(),
                    creditor.userId(), creditor.userName(),
                    settleAmount
            ));

            BigDecimal creditorRemaining = creditorAmount.subtract(settleAmount);
            BigDecimal debtorRemaining = debtorAmount.subtract(settleAmount);

            if (creditorRemaining.compareTo(EPSILON) > 0) {
                creditors.add(new BalanceResponse(creditor.userId(), creditor.userName(), creditorRemaining));
            }
            if (debtorRemaining.compareTo(EPSILON) > 0) {
                debtors.add(new BalanceResponse(debtor.userId(), debtor.userName(), debtorRemaining.negate()));
            }
        }

        return suggestions;
    }



    private List<ExpenseShare> buildEqualShares(Expense expense, BigDecimal amount, List<String> participantUserIds,
                                                 Map<String, User> memberUsersById) {
        int count = participantUserIds.size();
        BigDecimal baseShare = amount.divide(BigDecimal.valueOf(count), 2, RoundingMode.DOWN);
        BigDecimal remainder = amount.subtract(baseShare.multiply(BigDecimal.valueOf(count)));

        List<ExpenseShare> shares = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            BigDecimal shareAmount = (i == 0) ? baseShare.add(remainder) : baseShare;
            shares.add(ExpenseShare.builder()
                    .expense(expense)
                    .user(memberUsersById.get(participantUserIds.get(i)))
                    .shareAmount(shareAmount)
                    .build());
        }
        return shares;
    }

    // Splits in proportion to each participant's group weight. Rounds every share down to the
    // cent and hands the leftover cents out one at a time in participant order, so the shares
    // always add up to the total exactly (balances rely on an exact total).
    private List<ExpenseShare> buildWeightedShares(Expense expense, BigDecimal amount, List<String> participantUserIds,
                                                    Map<String, User> memberUsersById, Map<String, BigDecimal> weightsById) {
        BigDecimal totalWeight = participantUserIds.stream()
                .map(weightsById::get)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        if (totalWeight.signum() <= 0) {
            throw new BadRequestException("Participants' weights must add up to more than zero");
        }

        BigDecimal[] amounts = new BigDecimal[participantUserIds.size()];
        BigDecimal allocated = BigDecimal.ZERO;
        for (int i = 0; i < amounts.length; i++) {
            amounts[i] = amount.multiply(weightsById.get(participantUserIds.get(i)))
                    .divide(totalWeight, 2, RoundingMode.DOWN);
            allocated = allocated.add(amounts[i]);
        }
        long leftoverCents = amount.subtract(allocated).movePointRight(2).longValueExact();
        for (int i = 0; leftoverCents > 0; i = (i + 1) % amounts.length, leftoverCents--) {
            amounts[i] = amounts[i].add(EPSILON);
        }

        List<ExpenseShare> shares = new ArrayList<>();
        for (int i = 0; i < amounts.length; i++) {
            shares.add(ExpenseShare.builder()
                    .expense(expense)
                    .user(memberUsersById.get(participantUserIds.get(i)))
                    .shareAmount(amounts[i])
                    .build());
        }
        return shares;
    }

    private List<ExpenseShare> buildExactShares(Expense expense, BigDecimal amount, List<ExpenseShareInput> shareInputs,
                                                 Map<String, User> memberUsersById) {
        if (shareInputs == null || shareInputs.isEmpty()) {
            throw new BadRequestException("Exact split requires a list of shares");
        }

        BigDecimal sum = shareInputs.stream().map(ExpenseShareInput::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
        if (sum.compareTo(amount) != 0) {
            throw new BadRequestException("Share amounts (" + sum + ") must sum to the expense total (" + amount + ")");
        }

        return shareInputs.stream()
                .map(s -> ExpenseShare.builder()
                        .expense(expense)
                        .user(memberUsersById.get(s.userId()))
                        .shareAmount(s.amount())
                        .build())
                .toList();
    }

    private List<ExpenseShare> buildPercentageShares(Expense expense, BigDecimal amount, List<ExpenseShareInput> shareInputs,
                                                       Map<String, User> memberUsersById) {
        if (shareInputs == null || shareInputs.isEmpty()) {
            throw new BadRequestException("Percentage split requires a list of shares");
        }

        BigDecimal percentSum = shareInputs.stream().map(ExpenseShareInput::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
        if (percentSum.compareTo(BigDecimal.valueOf(100)) != 0) {
            throw new BadRequestException("Percentages (" + percentSum + ") must sum to 100");
        }

        List<BigDecimal> rawShares = shareInputs.stream()
                .map(s -> amount.multiply(s.amount()).divide(BigDecimal.valueOf(100), 2, RoundingMode.DOWN))
                .toList();
        BigDecimal remainder = amount.subtract(rawShares.stream().reduce(BigDecimal.ZERO, BigDecimal::add));

        List<ExpenseShare> shares = new ArrayList<>();
        for (int i = 0; i < shareInputs.size(); i++) {
            BigDecimal shareAmount = (i == 0) ? rawShares.get(i).add(remainder) : rawShares.get(i);
            shares.add(ExpenseShare.builder()
                    .expense(expense)
                    .user(memberUsersById.get(shareInputs.get(i).userId()))
                    .shareAmount(shareAmount)
                    .build());
        }
        return shares;
    }

    private ExpenseResponse toExpenseResponse(Expense expense) {
        return toExpenseResponse(expense, expenseReceiptRepository.existsByExpenseId(expense.getId()));
    }

    private ExpenseResponse toExpenseResponse(Expense expense, boolean hasReceipt) {
        List<ExpenseShareResponse> shareResponses = expense.getShares().stream()
                .map(s -> new ExpenseShareResponse(s.getUser().getId(), s.getUser().getName(), s.getShareAmount(),
                        s.getStatus(), s.getDisputeReason()))
                .toList();

        return new ExpenseResponse(
                expense.getId(),
                expense.getGroup().getId(),
                expense.getDescription(),
                expense.getAmount(),
                expense.getSplitType(),
                expense.getCategory(),
                expense.getPaidBy().getId(),
                expense.getPaidBy().getName(),
                expense.getCreatedAt(),
                hasReceipt,
                shareResponses
        );
    }

    private SettlementResponse toSettlementResponse(Settlement settlement) {
        return new SettlementResponse(
                settlement.getId(),
                settlement.getGroup().getId(),
                settlement.getFromUser().getId(),
                settlement.getFromUser().getName(),
                settlement.getToUser().getId(),
                settlement.getToUser().getName(),
                settlement.getAmount(),
                settlement.getSettledAt()
        );
    }
}
