package com.splitwise.service;

import com.splitwise.dto.ExpenseDtos.BalanceResponse;
import com.splitwise.dto.ExpenseDtos.CategoryBreakdown;
import com.splitwise.dto.ExpenseDtos.ExpenseResponse;
import com.splitwise.dto.ExpenseDtos.ExpenseShareResponse;
import com.splitwise.dto.ExpenseDtos.SettlementResponse;
import com.splitwise.dto.ExportDtos.GroupSummary;
import com.splitwise.dto.ExportDtos.MemberTotals;
import com.splitwise.dto.GroupDtos.GroupResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

// Gathers a group's summary for export. Every figure comes from the same service methods the
// app's tabs use, so the PDF can't disagree with what members see on screen; each of those
// methods also enforces group membership (403 for anyone else).
@Service
@RequiredArgsConstructor
public class GroupSummaryService {

    private final GroupService groupService;
    private final ExpenseService expenseService;

    public GroupSummary build(String groupId, String requesterUserId, ZoneId zone) {
        GroupResponse group = groupService.getGroup(groupId, requesterUserId);
        List<ExpenseResponse> expenses = expenseService.listGroupExpenses(groupId, requesterUserId).stream()
                .sorted(Comparator.comparing(ExpenseResponse::createdAt))
                .toList();
        List<SettlementResponse> settlements = expenseService.listSettlements(groupId, requesterUserId).stream()
                .sorted(Comparator.comparing(SettlementResponse::settledAt))
                .toList();
        List<BalanceResponse> balances = expenseService.getGroupBalances(groupId, requesterUserId);
        List<CategoryBreakdown> categories = expenseService.getCategoryBreakdown(groupId, requesterUserId).stream()
                .sorted(Comparator.comparing(CategoryBreakdown::totalAmount).reversed())
                .toList();

        Map<String, BigDecimal> paid = new HashMap<>();
        Map<String, BigDecimal> share = new HashMap<>();
        for (ExpenseResponse e : expenses) {
            paid.merge(e.paidByUserId(), e.amount(), BigDecimal::add);
            for (ExpenseShareResponse s : e.shares()) {
                share.merge(s.userId(), s.shareAmount(), BigDecimal::add);
            }
        }
        Map<String, BigDecimal> settledPaid = new HashMap<>();
        Map<String, BigDecimal> settledReceived = new HashMap<>();
        for (SettlementResponse s : settlements) {
            settledPaid.merge(s.fromUserId(), s.amount(), BigDecimal::add);
            settledReceived.merge(s.toUserId(), s.amount(), BigDecimal::add);
        }

        // One row per current member (the same set the Balances tab lists), by name.
        List<MemberTotals> members = balances.stream()
                .map(b -> new MemberTotals(
                        b.userId(),
                        b.userName(),
                        paid.getOrDefault(b.userId(), BigDecimal.ZERO),
                        share.getOrDefault(b.userId(), BigDecimal.ZERO),
                        settledPaid.getOrDefault(b.userId(), BigDecimal.ZERO),
                        settledReceived.getOrDefault(b.userId(), BigDecimal.ZERO),
                        b.netBalance()))
                .sorted(Comparator.comparing(MemberTotals::name, String.CASE_INSENSITIVE_ORDER))
                .toList();

        BigDecimal totalSpent = expenses.stream().map(ExpenseResponse::amount).reduce(BigDecimal.ZERO, BigDecimal::add);

        return new GroupSummary(
                group.name(),
                group.currency(),
                group.currencySymbol(),
                zone,
                Instant.now(),
                totalSpent,
                members,
                expenseService.suggestSettlements(groupId, requesterUserId),
                categories,
                expenses,
                settlements);
    }
}
