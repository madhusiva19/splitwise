package com.splitwise.dto;

import com.splitwise.dto.ExpenseDtos.CategoryBreakdown;
import com.splitwise.dto.ExpenseDtos.ExpenseResponse;
import com.splitwise.dto.ExpenseDtos.SettlementResponse;
import com.splitwise.dto.ExpenseDtos.SettlementSuggestion;
import com.splitwise.entity.Currency;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;

public class ExportDtos {

    // One row of the summary's balance table. net is the same figure the Balances tab shows
    // (ExpenseService.getGroupBalances); the other columns explain how it was reached:
    // net = paid - share - settlementsReceived + settlementsPaid.
    public record MemberTotals(
            String userId,
            String name,
            BigDecimal paid,
            BigDecimal share,
            BigDecimal settlementsPaid,
            BigDecimal settlementsReceived,
            BigDecimal net
    ) {}

    // Everything the group summary PDF shows, gathered up front so rendering is a pure
    // function of this record (and easy to test without a database).
    public record GroupSummary(
            String groupName,
            Currency currency,
            String currencySymbol,
            ZoneId zone,
            Instant generatedAt,
            BigDecimal totalSpent,
            List<MemberTotals> members,
            List<SettlementSuggestion> suggestions,
            List<CategoryBreakdown> categories,
            List<ExpenseResponse> expenses,          // oldest first
            List<SettlementResponse> settlements     // oldest first
    ) {}
}
