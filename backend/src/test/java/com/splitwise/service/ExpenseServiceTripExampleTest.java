package com.splitwise.service;

import com.splitwise.dto.ExpenseDtos.BalanceResponse;
import com.splitwise.dto.ExpenseDtos.SettlementSuggestion;
import com.splitwise.entity.*;
import com.splitwise.repository.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.mockito.Mockito.when;

// A real six-person trip: seven expenses, each shared by a different subset, some paid by
// people who aren't in the split. Checks the balances and that the suggested payments
// clear everyone.
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ExpenseServiceTripExampleTest {

    @Mock private ExpenseRepository expenseRepository;
    @Mock private ExpenseShareRepository expenseShareRepository;
    @Mock private GroupRepository groupRepository;
    @Mock private GroupMemberRepository groupMemberRepository;
    @Mock private SettlementRepository settlementRepository;
    @Mock private UserRepository userRepository;
    @Mock private NotificationService notificationService;
    @Mock private ExpenseReceiptRepository expenseReceiptRepository;
    @Mock private ExpenseHistoryService expenseHistoryService;
    @InjectMocks private ExpenseService expenseService;

    private static final String G = "trip";
    private final Map<String, User> people = new LinkedHashMap<>();
    private Group group;
    private final List<Expense> expenses = new ArrayList<>();
    private final List<ExpenseShare> shares = new ArrayList<>();

    @BeforeEach
    void setUp() {
        for (String n : List.of("Anna", "Madhu", "Push", "Kesh", "Niru", "Sailu")) {
            people.put(n, User.builder().id(n).name(n).email(n + "@x.com").build());
        }
        group = Group.builder().id(G).name("Trip").createdBy(people.get("Madhu")).build();
        when(groupRepository.findById(G)).thenReturn(Optional.of(group));
        when(groupMemberRepository.findByGroupId(G)).thenReturn(people.values().stream()
                .map(u -> GroupMember.builder().group(group).user(u).build()).toList());

        equal("Madhu", "715", "Madhu", "Push", "Kesh");
        equal("Madhu", "660", "Madhu", "Push", "Kesh", "Anna");
        equal("Push", "1200", "Push", "Madhu", "Kesh");
        equal("Niru", "500", "Niru", "Sailu", "Kesh", "Push", "Madhu");
        equal("Push", "500", "Push", "Madhu", "Kesh", "Anna");
        exact("Sailu", "600", Map.of("Sailu", "300", "Kesh", "300"));
        exact("Sailu", "750", Map.of("Madhu", "250", "Push", "250", "Niru", "250"));

        when(expenseRepository.findByGroupId(G)).thenReturn(expenses);
        when(expenseShareRepository.findByExpense_Group_Id(G)).thenReturn(shares);
        when(settlementRepository.findByGroupId(G)).thenReturn(List.of());
    }

    private void equal(String payer, String amount, String... participants) {
        BigDecimal total = new BigDecimal(amount);
        BigDecimal each = total.divide(BigDecimal.valueOf(participants.length), 2, RoundingMode.DOWN);
        BigDecimal remainder = total.subtract(each.multiply(BigDecimal.valueOf(participants.length)));
        Map<String, String> split = new LinkedHashMap<>();
        for (int i = 0; i < participants.length; i++) {
            split.put(participants[i], (i == 0 ? each.add(remainder) : each).toPlainString());
        }
        exact(payer, amount, split);
    }

    private void exact(String payer, String amount, Map<String, String> split) {
        Expense e = Expense.builder().id("e" + expenses.size()).group(group).paidBy(people.get(payer))
                .amount(new BigDecimal(amount)).description("x").splitType(SplitType.EXACT)
                .category(ExpenseCategory.OTHER).build();
        expenses.add(e);
        split.forEach((who, amt) -> shares.add(ExpenseShare.builder().expense(e).user(people.get(who))
                .shareAmount(new BigDecimal(amt)).build()));
    }

    @Test
    void balancesMatchTheHandCalculation() {
        Map<String, BigDecimal> net = new HashMap<>();
        for (BalanceResponse b : expenseService.getGroupBalances(G, "Madhu")) net.put(b.userId(), b.netBalance());

        // positive = is owed, negative = owes. Within 2 cents: the hand calculation keeps
        // fractions, while stored shares are whole cents.
        assertThat(net.get("Anna")).isCloseTo(new BigDecimal("-290.00"), within(new BigDecimal("0.02")));
        assertThat(net.get("Madhu")).isCloseTo(new BigDecimal("96.67"), within(new BigDecimal("0.02")));
        assertThat(net.get("Push")).isCloseTo(new BigDecimal("421.67"), within(new BigDecimal("0.02")));
        assertThat(net.get("Kesh")).isCloseTo(new BigDecimal("-1328.33"), within(new BigDecimal("0.02")));
        assertThat(net.get("Niru")).isCloseTo(new BigDecimal("150.00"), within(new BigDecimal("0.02")));
        assertThat(net.get("Sailu")).isCloseTo(new BigDecimal("950.00"), within(new BigDecimal("0.02")));
        assertThat(net.values().stream().reduce(BigDecimal.ZERO, BigDecimal::add).abs())
                .isLessThanOrEqualTo(new BigDecimal("0.01"));
    }

    @Test
    void suggestedPaymentsClearEveryoneInAtMostFiveTransfers() {
        List<SettlementSuggestion> plan = expenseService.suggestSettlements(G, "Madhu");
        assertThat(plan.size()).isLessThanOrEqualTo(5);

        Map<String, BigDecimal> remaining = new HashMap<>();
        for (BalanceResponse b : expenseService.getGroupBalances(G, "Madhu")) remaining.put(b.userId(), b.netBalance());
        for (SettlementSuggestion s : plan) {
            remaining.merge(s.fromUserId(), s.amount(), BigDecimal::add);
            remaining.merge(s.toUserId(), s.amount().negate(), BigDecimal::add);
        }
        assertThat(remaining.values()).allSatisfy(v -> assertThat(v.abs()).isLessThanOrEqualTo(new BigDecimal("0.01")));
    }
}
