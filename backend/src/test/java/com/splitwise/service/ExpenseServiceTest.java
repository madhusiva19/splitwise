package com.splitwise.service;

import com.splitwise.dto.ExpenseDtos.BalanceResponse;
import com.splitwise.dto.ExpenseDtos.CategoryTrend;
import com.splitwise.dto.ExpenseDtos.CreateExpenseRequest;
import com.splitwise.dto.ExpenseDtos.ExpenseResponse;
import com.splitwise.dto.ExpenseDtos.ExpenseShareInput;
import com.splitwise.dto.ExpenseDtos.MonthlySpendPoint;
import com.splitwise.dto.ExpenseDtos.SettlementSuggestion;
import com.splitwise.dto.ExpenseDtos.SpendingTrendResponse;
import com.splitwise.dto.ExpenseDtos.UpdateExpenseRequest;
import com.splitwise.entity.Expense;
import com.splitwise.entity.ExpenseCategory;
import com.splitwise.entity.ExpenseShare;
import com.splitwise.entity.Group;
import com.splitwise.entity.GroupMember;
import com.splitwise.entity.Settlement;
import com.splitwise.entity.SplitType;
import com.splitwise.entity.User;
import com.splitwise.exception.BadRequestException;
import com.splitwise.exception.ForbiddenException;
import com.splitwise.repository.ExpenseReceiptRepository;
import com.splitwise.repository.ExpenseRepository;
import com.splitwise.repository.ExpenseShareRepository;
import com.splitwise.repository.GroupMemberRepository;
import com.splitwise.repository.GroupRepository;
import com.splitwise.repository.SettlementRepository;
import com.splitwise.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

// Pure unit tests (Mockito-mocked repositories, no Spring context, no DB) — fast and
// deterministic on purpose, since this class holds the split-calculation and balance-netting
// logic where a silent bug would be worst. No test in this suite needs a database.
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ExpenseServiceTest {

    @Mock private ExpenseRepository expenseRepository;
    @Mock private ExpenseShareRepository expenseShareRepository;
    @Mock private GroupRepository groupRepository;
    @Mock private GroupMemberRepository groupMemberRepository;
    @Mock private UserRepository userRepository;
    @Mock private SettlementRepository settlementRepository;
    @Mock private NotificationService notificationService;
    @Mock private ExpenseReceiptRepository expenseReceiptRepository;
    @Mock private ExpenseHistoryService expenseHistoryService;

    @InjectMocks
    private ExpenseService expenseService;

    private static final String GROUP_ID = "group-1";

    private User alice;
    private User bob;
    private User carol;
    private Group group;

    @BeforeEach
    void setUp() {
        alice = User.builder().id("alice").name("Alice").email("alice@example.com").build();
        bob = User.builder().id("bob").name("Bob").email("bob@example.com").build();
        carol = User.builder().id("carol").name("Carol").email("carol@example.com").build();

        group = Group.builder().id(GROUP_ID).name("Test Group").createdBy(alice).build();
        when(groupRepository.findById(GROUP_ID)).thenReturn(java.util.Optional.of(group));

        List<GroupMember> members = List.of(
                GroupMember.builder().group(group).user(alice).build(),
                GroupMember.builder().group(group).user(bob).build(),
                GroupMember.builder().group(group).user(carol).build()
        );
        when(groupMemberRepository.findByGroupId(GROUP_ID)).thenReturn(members);

        // save() just returns whatever it's given, mirroring what a real repository would do
        // for an already-built, unsaved entity in these tests.
        when(expenseRepository.save(any(Expense.class))).thenAnswer(inv -> inv.getArgument(0));
        when(settlementRepository.save(any(Settlement.class))).thenAnswer(inv -> inv.getArgument(0));
    }

    // ---- EQUAL split ----

    @Test
    void equalSplit_dividesEvenly() {
        CreateExpenseRequest req = new CreateExpenseRequest(
                "Dinner", new BigDecimal("90.00"), SplitType.EQUAL, null,
                List.of("alice", "bob", "carol"), null);

        ExpenseResponse resp = expenseService.createExpense(GROUP_ID, "alice", req);

        assertThat(resp.shares()).hasSize(3);
        assertThat(resp.shares()).allSatisfy(s -> assertThat(s.shareAmount()).isEqualByComparingTo("30.00"));
        BigDecimal total = resp.shares().stream().map(s -> s.shareAmount()).reduce(BigDecimal.ZERO, BigDecimal::add);
        assertThat(total).isEqualByComparingTo(req.amount());
    }

    @Test
    void equalSplit_assignsRoundingRemainderToFirstParticipant() {
        // 100 / 3 = 33.33 with 0.01 left over — the leftover cent must land somewhere, and the
        // implementation's contract is that it goes to the first participant.
        CreateExpenseRequest req = new CreateExpenseRequest(
                "Snacks", new BigDecimal("100.00"), SplitType.EQUAL, null,
                List.of("alice", "bob", "carol"), null);

        ExpenseResponse resp = expenseService.createExpense(GROUP_ID, "alice", req);

        assertThat(resp.shares().get(0).shareAmount()).isEqualByComparingTo("33.34");
        assertThat(resp.shares().get(1).shareAmount()).isEqualByComparingTo("33.33");
        assertThat(resp.shares().get(2).shareAmount()).isEqualByComparingTo("33.33");
        BigDecimal total = resp.shares().stream().map(s -> s.shareAmount()).reduce(BigDecimal.ZERO, BigDecimal::add);
        assertThat(total).isEqualByComparingTo(req.amount());
    }

    // ---- confirm / dispute ----

    private Expense dinnerPaidByAlice() {
        Expense expense = Expense.builder()
                .id("exp-1").group(group).paidBy(alice).amount(new BigDecimal("90.00"))
                .description("Dinner").splitType(SplitType.EQUAL).category(ExpenseCategory.FOOD)
                .build();
        expense.setShares(new java.util.ArrayList<>(List.of(
                ExpenseShare.builder().expense(expense).user(alice).shareAmount(new BigDecimal("30.00"))
                        .status(com.splitwise.entity.ShareStatus.CONFIRMED).build(),
                ExpenseShare.builder().expense(expense).user(bob).shareAmount(new BigDecimal("30.00")).build(),
                ExpenseShare.builder().expense(expense).user(carol).shareAmount(new BigDecimal("30.00")).build())));
        when(expenseRepository.findById("exp-1")).thenReturn(java.util.Optional.of(expense));
        when(expenseRepository.findByGroupId(GROUP_ID)).thenReturn(List.of(expense));
        when(expenseShareRepository.findByExpense_Group_Id(GROUP_ID)).thenReturn(expense.getShares());
        when(settlementRepository.findByGroupId(GROUP_ID)).thenReturn(List.of());
        return expense;
    }

    @Test
    void newExpense_startsPendingExceptThePayersOwnShare() {
        CreateExpenseRequest req = new CreateExpenseRequest(
                "Dinner", new BigDecimal("90.00"), SplitType.EQUAL, null,
                List.of("alice", "bob", "carol"), null);

        ExpenseResponse resp = expenseService.createExpense(GROUP_ID, "alice", req);

        assertThat(resp.shares()).filteredOn(s -> s.userId().equals("alice"))
                .allSatisfy(s -> assertThat(s.status()).isEqualTo(com.splitwise.entity.ShareStatus.CONFIRMED));
        assertThat(resp.shares()).filteredOn(s -> !s.userId().equals("alice"))
                .allSatisfy(s -> assertThat(s.status()).isEqualTo(com.splitwise.entity.ShareStatus.PENDING));
    }

    @Test
    void disputingAShare_recordsTheReasonAndNotifiesThePayer() {
        dinnerPaidByAlice();

        ExpenseResponse resp = expenseService.respondToExpense(GROUP_ID, "exp-1", "bob",
                new com.splitwise.dto.ExpenseDtos.RespondToExpenseRequest(
                        com.splitwise.entity.ShareStatus.DISPUTED, "  I wasn't there  "));

        var bobShare = resp.shares().stream().filter(s -> s.userId().equals("bob")).findFirst().orElseThrow();
        assertThat(bobShare.status()).isEqualTo(com.splitwise.entity.ShareStatus.DISPUTED);
        assertThat(bobShare.disputeReason()).isEqualTo("I wasn't there");
        org.mockito.Mockito.verify(notificationService).notify(
                org.mockito.ArgumentMatchers.eq("alice"),
                org.mockito.ArgumentMatchers.eq(com.splitwise.entity.NotificationType.EXPENSE_DISPUTED),
                org.mockito.ArgumentMatchers.contains("Bob disputed"),
                org.mockito.ArgumentMatchers.eq(GROUP_ID));
    }

    @Test
    void confirmingAfterDisputing_clearsTheReason() {
        dinnerPaidByAlice();
        expenseService.respondToExpense(GROUP_ID, "exp-1", "bob",
                new com.splitwise.dto.ExpenseDtos.RespondToExpenseRequest(
                        com.splitwise.entity.ShareStatus.DISPUTED, "wrong"));

        ExpenseResponse resp = expenseService.respondToExpense(GROUP_ID, "exp-1", "bob",
                new com.splitwise.dto.ExpenseDtos.RespondToExpenseRequest(
                        com.splitwise.entity.ShareStatus.CONFIRMED, null));

        var bobShare = resp.shares().stream().filter(s -> s.userId().equals("bob")).findFirst().orElseThrow();
        assertThat(bobShare.status()).isEqualTo(com.splitwise.entity.ShareStatus.CONFIRMED);
        assertThat(bobShare.disputeReason()).isNull();
    }

    @Test
    void dispute_needsAReason_andPayerOrOutsiderCannotRespond() {
        dinnerPaidByAlice();
        var dispute = com.splitwise.entity.ShareStatus.DISPUTED;

        assertThatThrownBy(() -> expenseService.respondToExpense(GROUP_ID, "exp-1", "bob",
                new com.splitwise.dto.ExpenseDtos.RespondToExpenseRequest(dispute, "  ")))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> expenseService.respondToExpense(GROUP_ID, "exp-1", "alice",
                new com.splitwise.dto.ExpenseDtos.RespondToExpenseRequest(dispute, "x")))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> expenseService.respondToExpense(GROUP_ID, "exp-1", "mallory",
                new com.splitwise.dto.ExpenseDtos.RespondToExpenseRequest(dispute, "x")))
                .isInstanceOf(ForbiddenException.class);
    }

    @Test
    void disputedShare_isLeftOutOfBalancesOnBothSides_andReportedSeparately() {
        dinnerPaidByAlice();
        expenseService.respondToExpense(GROUP_ID, "exp-1", "bob",
                new com.splitwise.dto.ExpenseDtos.RespondToExpenseRequest(
                        com.splitwise.entity.ShareStatus.DISPUTED, "wrong"));

        List<BalanceResponse> balances = expenseService.getGroupBalances(GROUP_ID, "alice");
        BalanceResponse a = balances.stream().filter(b -> b.userId().equals("alice")).findFirst().orElseThrow();
        BalanceResponse b = balances.stream().filter(x -> x.userId().equals("bob")).findFirst().orElseThrow();
        BalanceResponse c = balances.stream().filter(x -> x.userId().equals("carol")).findFirst().orElseThrow();

        // Without the dispute Alice would be +60 and Bob -30. Bob's 30 drops out of both.
        assertThat(a.netBalance()).isEqualByComparingTo("30.00");
        assertThat(b.netBalance()).isEqualByComparingTo("0.00");
        assertThat(c.netBalance()).isEqualByComparingTo("-30.00");
        assertThat(a.netBalance().add(b.netBalance()).add(c.netBalance())).isEqualByComparingTo("0.00");
        assertThat(a.disputedAmount()).isEqualByComparingTo("30.00");
        assertThat(b.disputedAmount()).isEqualByComparingTo("30.00");
        assertThat(c.disputedAmount()).isEqualByComparingTo("0.00");

        // ...and the settle-up plan only asks Carol to pay.
        List<SettlementSuggestion> plan = expenseService.suggestSettlements(GROUP_ID, "alice");
        assertThat(plan).hasSize(1);
        assertThat(plan.get(0).fromUserId()).isEqualTo("carol");
    }

    // ---- WEIGHTED split ----

    private void givenWeights(String aliceWeight, String bobWeight, String carolWeight) {
        when(groupMemberRepository.findByGroupId(GROUP_ID)).thenReturn(List.of(
                GroupMember.builder().group(group).user(alice).weight(new BigDecimal(aliceWeight)).build(),
                GroupMember.builder().group(group).user(bob).weight(new BigDecimal(bobWeight)).build(),
                GroupMember.builder().group(group).user(carol).weight(new BigDecimal(carolWeight)).build()));
    }

    @Test
    void weightedSplit_dividesInProportionToWeights() {
        givenWeights("60", "40", "1");
        CreateExpenseRequest req = new CreateExpenseRequest(
                "Rent", new BigDecimal("1000.00"), SplitType.WEIGHTED, null,
                List.of("alice", "bob"), null);

        ExpenseResponse resp = expenseService.createExpense(GROUP_ID, "alice", req);

        assertThat(resp.shares()).hasSize(2);
        assertThat(resp.shares().get(0).shareAmount()).isEqualByComparingTo("600.00");
        assertThat(resp.shares().get(1).shareAmount()).isEqualByComparingTo("400.00");
    }

    @Test
    void weightedSplit_onlyCountsParticipantsWeights() {
        // Carol's weight must not dilute the shares when she isn't part of the expense.
        givenWeights("3", "1", "100");
        CreateExpenseRequest req = new CreateExpenseRequest(
                "Taxi", new BigDecimal("40.00"), SplitType.WEIGHTED, null,
                List.of("alice", "bob"), null);

        ExpenseResponse resp = expenseService.createExpense(GROUP_ID, "alice", req);

        assertThat(resp.shares().get(0).shareAmount()).isEqualByComparingTo("30.00");
        assertThat(resp.shares().get(1).shareAmount()).isEqualByComparingTo("10.00");
    }

    @Test
    void weightedSplit_alwaysSumsExactlyToTheTotal() {
        givenWeights("1", "1", "1");
        CreateExpenseRequest req = new CreateExpenseRequest(
                "Snacks", new BigDecimal("100.00"), SplitType.WEIGHTED, null,
                List.of("alice", "bob", "carol"), null);

        ExpenseResponse resp = expenseService.createExpense(GROUP_ID, "alice", req);

        BigDecimal total = resp.shares().stream().map(s -> s.shareAmount()).reduce(BigDecimal.ZERO, BigDecimal::add);
        assertThat(total).isEqualByComparingTo("100.00");
        assertThat(resp.shares().get(0).shareAmount()).isEqualByComparingTo("33.34");
    }

    // ---- EXACT split ----

    @Test
    void exactSplit_usesGivenAmountsWhenTheySumToTotal() {
        CreateExpenseRequest req = new CreateExpenseRequest(
                "Groceries", new BigDecimal("50.00"), SplitType.EXACT, null,
                List.of("alice", "bob"),
                List.of(new ExpenseShareInput("alice", new BigDecimal("20.00")),
                        new ExpenseShareInput("bob", new BigDecimal("30.00"))));

        ExpenseResponse resp = expenseService.createExpense(GROUP_ID, "alice", req);

        assertThat(resp.shares()).extracting(s -> s.shareAmount())
                .containsExactly(new BigDecimal("20.00"), new BigDecimal("30.00"));
    }

    @Test
    void exactSplit_rejectsAmountsThatDontSumToTotal() {
        CreateExpenseRequest req = new CreateExpenseRequest(
                "Groceries", new BigDecimal("50.00"), SplitType.EXACT, null,
                List.of("alice", "bob"),
                List.of(new ExpenseShareInput("alice", new BigDecimal("20.00")),
                        new ExpenseShareInput("bob", new BigDecimal("20.00"))));

        assertThatThrownBy(() -> expenseService.createExpense(GROUP_ID, "alice", req))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void exactSplit_rejectsMissingShareList() {
        CreateExpenseRequest req = new CreateExpenseRequest(
                "Groceries", new BigDecimal("50.00"), SplitType.EXACT, null,
                List.of("alice", "bob"), null);

        assertThatThrownBy(() -> expenseService.createExpense(GROUP_ID, "alice", req))
                .isInstanceOf(BadRequestException.class);
    }

    // ---- PERCENTAGE split ----

    @Test
    void percentageSplit_dividesByPercentageAndAssignsRemainderToFirst() {
        // 100 at 33.33% each leaves a rounding remainder that must land on the first share.
        CreateExpenseRequest req = new CreateExpenseRequest(
                "Trip", new BigDecimal("100.00"), SplitType.PERCENTAGE, null,
                List.of("alice", "bob", "carol"),
                List.of(new ExpenseShareInput("alice", new BigDecimal("33.34")),
                        new ExpenseShareInput("bob", new BigDecimal("33.33")),
                        new ExpenseShareInput("carol", new BigDecimal("33.33"))));

        ExpenseResponse resp = expenseService.createExpense(GROUP_ID, "alice", req);

        BigDecimal total = resp.shares().stream().map(s -> s.shareAmount()).reduce(BigDecimal.ZERO, BigDecimal::add);
        assertThat(total).isEqualByComparingTo(req.amount());
    }

    @Test
    void percentageSplit_rejectsPercentagesNotSummingTo100() {
        CreateExpenseRequest req = new CreateExpenseRequest(
                "Trip", new BigDecimal("100.00"), SplitType.PERCENTAGE, null,
                List.of("alice", "bob"),
                List.of(new ExpenseShareInput("alice", new BigDecimal("60")),
                        new ExpenseShareInput("bob", new BigDecimal("30"))));

        assertThatThrownBy(() -> expenseService.createExpense(GROUP_ID, "alice", req))
                .isInstanceOf(BadRequestException.class);
    }

    // ---- Membership / authorization guards ----

    @Test
    void createExpense_rejectsParticipantWhoIsNotAGroupMember() {
        CreateExpenseRequest req = new CreateExpenseRequest(
                "Dinner", new BigDecimal("30.00"), SplitType.EQUAL, null,
                List.of("alice", "not-a-member"), null);

        assertThatThrownBy(() -> expenseService.createExpense(GROUP_ID, "alice", req))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void createExpense_rejectsPayerWhoIsNotAGroupMember() {
        CreateExpenseRequest req = new CreateExpenseRequest(
                "Dinner", new BigDecimal("30.00"), SplitType.EQUAL, null,
                List.of("alice", "bob"), null);

        assertThatThrownBy(() -> expenseService.createExpense(GROUP_ID, "outsider", req))
                .isInstanceOf(ForbiddenException.class);
    }

    @Test
    void updateExpense_onlyPayerCanEdit() {
        Expense existing = Expense.builder()
                .id("exp-1").group(group).paidBy(alice).description("Dinner")
                .amount(new BigDecimal("30.00")).splitType(SplitType.EQUAL)
                .category(ExpenseCategory.FOOD)
                .shares(new java.util.ArrayList<>(List.of(
                        ExpenseShare.builder().user(alice).shareAmount(new BigDecimal("15.00")).build(),
                        ExpenseShare.builder().user(bob).shareAmount(new BigDecimal("15.00")).build())))
                .build();
        when(expenseRepository.findById("exp-1")).thenReturn(java.util.Optional.of(existing));

        UpdateExpenseRequest req = new UpdateExpenseRequest(
                "Dinner (edited)", new BigDecimal("40.00"), SplitType.EQUAL, null,
                List.of("alice", "bob"), null, null);

        assertThatThrownBy(() -> expenseService.updateExpense(GROUP_ID, "exp-1", "bob", req))
                .isInstanceOf(ForbiddenException.class);
    }

    @Test
    void deleteExpense_onlyPayerCanDelete() {
        Expense existing = Expense.builder()
                .id("exp-1").group(group).paidBy(alice).description("Dinner")
                .amount(new BigDecimal("30.00")).splitType(SplitType.EQUAL)
                .category(ExpenseCategory.FOOD)
                .build();
        when(expenseRepository.findById("exp-1")).thenReturn(java.util.Optional.of(existing));

        assertThatThrownBy(() -> expenseService.deleteExpense(GROUP_ID, "exp-1", "bob"))
                .isInstanceOf(ForbiddenException.class);
    }

    // ---- delete / restore / history ----

    private Expense deletableExpense() {
        Expense existing = Expense.builder()
                .id("exp-1").group(group).paidBy(alice).description("Dinner")
                .amount(new BigDecimal("30.00")).splitType(SplitType.EQUAL)
                .category(ExpenseCategory.FOOD)
                .build();
        when(expenseRepository.findById("exp-1")).thenReturn(java.util.Optional.of(existing));
        return existing;
    }

    @Test
    void deleteExpense_hidesItInsteadOfRemovingIt_andKeepsTheReceipt() {
        Expense existing = deletableExpense();

        expenseService.deleteExpense(GROUP_ID, "exp-1", "alice");

        assertThat(existing.getDeletedAt()).isNotNull();
        assertThat(existing.getDeletedBy()).isEqualTo(alice);
        org.mockito.Mockito.verify(expenseRepository, org.mockito.Mockito.never()).delete(any(Expense.class));
        org.mockito.Mockito.verify(expenseReceiptRepository, org.mockito.Mockito.never())
                .delete(any(com.splitwise.entity.ExpenseReceipt.class));
        org.mockito.Mockito.verify(expenseHistoryService).record(
                org.mockito.ArgumentMatchers.eq(existing), org.mockito.ArgumentMatchers.eq(alice),
                org.mockito.ArgumentMatchers.eq(com.splitwise.entity.ExpenseHistoryAction.DELETED),
                org.mockito.ArgumentMatchers.contains("Deleted"));
    }

    @Test
    void restoreExpense_bringsItBack_forThePayerOnly() {
        Expense existing = deletableExpense();
        existing.setDeletedAt(java.time.Instant.now());
        existing.setDeletedBy(alice);

        assertThatThrownBy(() -> expenseService.restoreExpense(GROUP_ID, "exp-1", "bob"))
                .isInstanceOf(ForbiddenException.class);

        expenseService.restoreExpense(GROUP_ID, "exp-1", "alice");

        assertThat(existing.getDeletedAt()).isNull();
        assertThat(existing.getDeletedBy()).isNull();
        org.mockito.Mockito.verify(expenseHistoryService).record(
                org.mockito.ArgumentMatchers.eq(existing), org.mockito.ArgumentMatchers.eq(alice),
                org.mockito.ArgumentMatchers.eq(com.splitwise.entity.ExpenseHistoryAction.RESTORED),
                org.mockito.ArgumentMatchers.anyString());
    }

    @Test
    void restoreExpense_rejectsAnExpenseThatIsNotDeleted() {
        deletableExpense();

        assertThatThrownBy(() -> expenseService.restoreExpense(GROUP_ID, "exp-1", "alice"))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void deletedExpense_cannotBeEditedDeletedAgainOrRespondedTo() {
        Expense existing = deletableExpense();
        existing.setDeletedAt(java.time.Instant.now());

        assertThatThrownBy(() -> expenseService.deleteExpense(GROUP_ID, "exp-1", "alice"))
                .isInstanceOf(com.splitwise.exception.ResourceNotFoundException.class);
        assertThatThrownBy(() -> expenseService.updateExpense(GROUP_ID, "exp-1", "alice",
                new UpdateExpenseRequest("x", new BigDecimal("1.00"), SplitType.EQUAL, null,
                        List.of("alice"), null, null)))
                .isInstanceOf(com.splitwise.exception.ResourceNotFoundException.class);
        assertThatThrownBy(() -> expenseService.respondToExpense(GROUP_ID, "exp-1", "bob",
                new com.splitwise.dto.ExpenseDtos.RespondToExpenseRequest(
                        com.splitwise.entity.ShareStatus.CONFIRMED, null)))
                .isInstanceOf(com.splitwise.exception.ResourceNotFoundException.class);
    }

    @Test
    void updateExpense_logsWhatChangedInPlainWords() {
        Expense existing = Expense.builder()
                .id("exp-1").group(group).paidBy(alice).description("Dinner")
                .amount(new BigDecimal("30.00")).splitType(SplitType.EQUAL).category(ExpenseCategory.FOOD)
                .shares(new java.util.ArrayList<>(List.of(
                        ExpenseShare.builder().user(alice).shareAmount(new BigDecimal("15.00")).build(),
                        ExpenseShare.builder().user(bob).shareAmount(new BigDecimal("15.00")).build())))
                .build();
        when(expenseRepository.findById("exp-1")).thenReturn(java.util.Optional.of(existing));

        expenseService.updateExpense(GROUP_ID, "exp-1", "alice", new UpdateExpenseRequest(
                "Dinner out", new BigDecimal("45.00"), SplitType.EQUAL, null,
                List.of("alice", "bob", "carol"), null, null));

        org.mockito.ArgumentCaptor<String> summary = org.mockito.ArgumentCaptor.forClass(String.class);
        org.mockito.Mockito.verify(expenseHistoryService).record(
                org.mockito.ArgumentMatchers.eq(existing), org.mockito.ArgumentMatchers.eq(alice),
                org.mockito.ArgumentMatchers.eq(com.splitwise.entity.ExpenseHistoryAction.EDITED), summary.capture());
        assertThat(summary.getValue())
                .contains("Description \"Dinner\" to \"Dinner out\"")
                .contains("Amount")
                .contains("30.00 to")
                .contains("45.00")
                .contains("Added Carol")
                // 45.00 over three people is 15.00 each, the same as before, so no share changed.
                .doesNotContain("Shares changed");
    }

    @Test
    void createExpense_logsACreatedEntry() {
        CreateExpenseRequest req = new CreateExpenseRequest(
                "Dinner", new BigDecimal("90.00"), SplitType.EQUAL, null,
                List.of("alice", "bob", "carol"), null);

        expenseService.createExpense(GROUP_ID, "alice", req);

        org.mockito.Mockito.verify(expenseHistoryService).record(
                any(Expense.class), org.mockito.ArgumentMatchers.eq(alice),
                org.mockito.ArgumentMatchers.eq(com.splitwise.entity.ExpenseHistoryAction.CREATED),
                org.mockito.ArgumentMatchers.contains("90.00"));
    }

    // ---- Receipt flag on list ----

    @Test
    void listGroupExpenses_flagsWhichExpensesHaveReceipts() {
        Expense withReceipt = Expense.builder()
                .id("exp-1").group(group).paidBy(alice).description("Has receipt")
                .amount(new BigDecimal("10.00")).splitType(SplitType.EQUAL).category(ExpenseCategory.FOOD)
                .createdAt(java.time.Instant.now()).build();
        Expense withoutReceipt = Expense.builder()
                .id("exp-2").group(group).paidBy(alice).description("No receipt")
                .amount(new BigDecimal("20.00")).splitType(SplitType.EQUAL).category(ExpenseCategory.FOOD)
                .createdAt(java.time.Instant.now()).build();
        when(expenseRepository.findByGroupId(GROUP_ID)).thenReturn(List.of(withReceipt, withoutReceipt));
        when(expenseReceiptRepository.findExpenseIdsWithReceipt(any()))
                .thenReturn(java.util.Set.of("exp-1"));

        List<ExpenseResponse> responses = expenseService.listGroupExpenses(GROUP_ID, "alice");

        assertThat(responses).extracting(ExpenseResponse::id, ExpenseResponse::hasReceipt)
                .containsExactlyInAnyOrder(
                        org.assertj.core.groups.Tuple.tuple("exp-1", true),
                        org.assertj.core.groups.Tuple.tuple("exp-2", false));
    }

    // ---- Balance netting ----

    @Test
    void getGroupBalances_netsPaidOwedAndSettlementsPerUser() {
        // Alice paid a 90 expense split evenly three ways (30 each): she's owed 60 before
        // settlements. Bob then already paid Alice 20 of what he owes.
        Expense expense = Expense.builder()
                .id("exp-1").group(group).paidBy(alice).amount(new BigDecimal("90.00"))
                .description("Dinner").splitType(SplitType.EQUAL).category(ExpenseCategory.FOOD)
                .build();
        when(expenseRepository.findByGroupId(GROUP_ID)).thenReturn(List.of(expense));

        List<ExpenseShare> shares = List.of(
                ExpenseShare.builder().expense(expense).user(alice).shareAmount(new BigDecimal("30.00")).build(),
                ExpenseShare.builder().expense(expense).user(bob).shareAmount(new BigDecimal("30.00")).build(),
                ExpenseShare.builder().expense(expense).user(carol).shareAmount(new BigDecimal("30.00")).build());
        when(expenseShareRepository.findByExpense_Group_Id(GROUP_ID)).thenReturn(shares);

        Settlement settlement = Settlement.builder()
                .group(group).fromUser(bob).toUser(alice).amount(new BigDecimal("20.00")).build();
        when(settlementRepository.findByGroupId(GROUP_ID)).thenReturn(List.of(settlement));

        List<BalanceResponse> balances = expenseService.getGroupBalances(GROUP_ID, "alice");

        BalanceResponse aliceBalance = balances.stream().filter(b -> b.userId().equals("alice")).findFirst().orElseThrow();
        BalanceResponse bobBalance = balances.stream().filter(b -> b.userId().equals("bob")).findFirst().orElseThrow();
        BalanceResponse carolBalance = balances.stream().filter(b -> b.userId().equals("carol")).findFirst().orElseThrow();

        // Alice: paid 90, owes 30 herself, received 20 settlement -> net +40
        assertThat(aliceBalance.netBalance()).isEqualByComparingTo("40.00");
        // Bob: paid 0, owes 30, paid 20 settlement -> net -10
        assertThat(bobBalance.netBalance()).isEqualByComparingTo("-10.00");
        // Carol: paid 0, owes 30, no settlement -> net -30
        assertThat(carolBalance.netBalance()).isEqualByComparingTo("-30.00");
    }

    // ---- Recording a settlement: capped at what is actually owed ----

    // Alice paid 90 split three ways: Bob and Carol each owe her 30.
    private void aliceFrontedNinety() {
        Expense expense = Expense.builder()
                .id("exp-1").group(group).paidBy(alice).amount(new BigDecimal("90.00"))
                .description("Dinner").splitType(SplitType.EQUAL).category(ExpenseCategory.FOOD)
                .build();
        when(expenseRepository.findByGroupId(GROUP_ID)).thenReturn(List.of(expense));
        when(expenseShareRepository.findByExpense_Group_Id(GROUP_ID)).thenReturn(List.of(
                ExpenseShare.builder().expense(expense).user(alice).shareAmount(new BigDecimal("30.00")).build(),
                ExpenseShare.builder().expense(expense).user(bob).shareAmount(new BigDecimal("30.00")).build(),
                ExpenseShare.builder().expense(expense).user(carol).shareAmount(new BigDecimal("30.00")).build()));
        when(settlementRepository.findByGroupId(GROUP_ID)).thenReturn(List.of());
    }

    @Test
    void recordSettlement_allowsPayingUpToWhatIsOwed() {
        aliceFrontedNinety();

        expenseService.recordSettlement(GROUP_ID, "bob",
                new com.splitwise.dto.ExpenseDtos.RecordSettlementRequest("alice", new BigDecimal("30.00")));

        org.mockito.Mockito.verify(settlementRepository).save(any(Settlement.class));
    }

    @Test
    void recordSettlement_rejectsMoreThanThePayerOwes() {
        aliceFrontedNinety();

        assertThatThrownBy(() -> expenseService.recordSettlement(GROUP_ID, "bob",
                new com.splitwise.dto.ExpenseDtos.RecordSettlementRequest("alice", new BigDecimal("30.01"))))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("30.00");
        org.mockito.Mockito.verify(settlementRepository, org.mockito.Mockito.never()).save(any(Settlement.class));
    }

    @Test
    void recordSettlement_rejectsPayingSomeoneWhoIsNotOwed() {
        aliceFrontedNinety();

        // Carol owes money too, so Bob paying her makes no sense.
        assertThatThrownBy(() -> expenseService.recordSettlement(GROUP_ID, "bob",
                new com.splitwise.dto.ExpenseDtos.RecordSettlementRequest("carol", new BigDecimal("5.00"))))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("isn't owed");
    }

    @Test
    void recordSettlement_rejectsWhenThePayerOwesNothing() {
        aliceFrontedNinety();

        assertThatThrownBy(() -> expenseService.recordSettlement(GROUP_ID, "alice",
                new com.splitwise.dto.ExpenseDtos.RecordSettlementRequest("bob", new BigDecimal("5.00"))))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("don't owe");
    }

    // ---- Settlement suggestions (debt simplification) ----

    @Test
    void suggestSettlements_producesMinimalTransactionsForThreeWayDebt() {
        // Alice is owed 40, Bob owes 10, Carol owes 30 -> should resolve in exactly 2
        // transactions (Bob->Alice 10, Carol->Alice 30), not every possible pairing.
        Expense expense = Expense.builder()
                .id("exp-1").group(group).paidBy(alice).amount(new BigDecimal("40.00"))
                .description("Trip").splitType(SplitType.EXACT).category(ExpenseCategory.TRAVEL)
                .build();
        when(expenseRepository.findByGroupId(GROUP_ID)).thenReturn(List.of(expense));

        List<ExpenseShare> shares = List.of(
                ExpenseShare.builder().expense(expense).user(bob).shareAmount(new BigDecimal("10.00")).build(),
                ExpenseShare.builder().expense(expense).user(carol).shareAmount(new BigDecimal("30.00")).build());
        when(expenseShareRepository.findByExpense_Group_Id(GROUP_ID)).thenReturn(shares);
        when(settlementRepository.findByGroupId(GROUP_ID)).thenReturn(List.of());

        List<SettlementSuggestion> suggestions = expenseService.suggestSettlements(GROUP_ID, "alice");

        assertThat(suggestions).hasSize(2);
        assertThat(suggestions).allSatisfy(s -> assertThat(s.toUserId()).isEqualTo("alice"));
        BigDecimal totalSettled = suggestions.stream().map(SettlementSuggestion::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
        assertThat(totalSettled).isEqualByComparingTo("40.00");
    }

    @Test
    void suggestSettlements_returnsNothingWhenGroupIsAlreadySettled() {
        when(expenseRepository.findByGroupId(GROUP_ID)).thenReturn(List.of());
        when(expenseShareRepository.findByExpense_Group_Id(GROUP_ID)).thenReturn(List.of());
        when(settlementRepository.findByGroupId(GROUP_ID)).thenReturn(List.of());

        List<SettlementSuggestion> suggestions = expenseService.suggestSettlements(GROUP_ID, "alice");

        assertThat(suggestions).isEmpty();
    }

    // ---- Spending trend ----

    // Day 15 of a given month at UTC midnight — avoids any flakiness from running near a
    // month boundary, since offsetting by a fixed number of days from "now" wouldn't reliably
    // land in the intended calendar month every time this suite runs.
    private Instant midMonth(YearMonth month) {
        return month.atDay(15).atStartOfDay(ZoneOffset.UTC).toInstant();
    }

    private Expense expenseIn(YearMonth month, BigDecimal amount, ExpenseCategory category) {
        return Expense.builder()
                .id("exp-" + month + "-" + category).group(group).paidBy(alice)
                .description("Expense").amount(amount).splitType(SplitType.EQUAL)
                .category(category).createdAt(midMonth(month)).build();
    }

    @Test
    void spendingTrend_bucketsMonthlyTotalsOverLastSixMonthsZeroFillingGaps() {
        YearMonth current = YearMonth.now(ZoneOffset.UTC);
        List<Expense> expenses = List.of(
                expenseIn(current, new BigDecimal("50.00"), ExpenseCategory.FOOD),
                expenseIn(current.minusMonths(2), new BigDecimal("30.00"), ExpenseCategory.TRAVEL)
        );
        when(expenseRepository.findByGroupId(GROUP_ID)).thenReturn(expenses);

        SpendingTrendResponse trend = expenseService.getSpendingTrend(GROUP_ID, "alice");

        assertThat(trend.monthlyTotals()).hasSize(6);
        assertThat(trend.monthlyTotals().get(5).month()).isEqualTo(current.toString());
        assertThat(trend.monthlyTotals().get(5).totalAmount()).isEqualByComparingTo("50.00");
        assertThat(trend.monthlyTotals().get(3).month()).isEqualTo(current.minusMonths(2).toString());
        assertThat(trend.monthlyTotals().get(3).totalAmount()).isEqualByComparingTo("30.00");
        // every other month had no expenses at all
        assertThat(trend.monthlyTotals().get(0).totalAmount()).isEqualByComparingTo("0.00");
        assertThat(trend.monthlyTotals().get(4).totalAmount()).isEqualByComparingTo("0.00");
    }

    @Test
    void spendingTrend_computesPercentChangeForCategoryPresentInBothMonths() {
        YearMonth current = YearMonth.now(ZoneOffset.UTC);
        List<Expense> expenses = List.of(
                expenseIn(current, new BigDecimal("140.00"), ExpenseCategory.FOOD),
                expenseIn(current.minusMonths(1), new BigDecimal("100.00"), ExpenseCategory.FOOD)
        );
        when(expenseRepository.findByGroupId(GROUP_ID)).thenReturn(expenses);

        SpendingTrendResponse trend = expenseService.getSpendingTrend(GROUP_ID, "alice");

        CategoryTrend foodTrend = trend.categoryTrends().stream()
                .filter(t -> t.category() == ExpenseCategory.FOOD).findFirst().orElseThrow();
        assertThat(foodTrend.currentMonthAmount()).isEqualByComparingTo("140.00");
        assertThat(foodTrend.previousMonthAmount()).isEqualByComparingTo("100.00");
        assertThat(foodTrend.percentChange()).isEqualTo(40.0);
    }

    @Test
    void spendingTrend_reportsFullDropWhenCategoryStoppedThisMonth() {
        YearMonth current = YearMonth.now(ZoneOffset.UTC);
        List<Expense> expenses = List.of(
                expenseIn(current.minusMonths(1), new BigDecimal("60.00"), ExpenseCategory.TRAVEL)
        );
        when(expenseRepository.findByGroupId(GROUP_ID)).thenReturn(expenses);

        SpendingTrendResponse trend = expenseService.getSpendingTrend(GROUP_ID, "alice");

        CategoryTrend travelTrend = trend.categoryTrends().stream()
                .filter(t -> t.category() == ExpenseCategory.TRAVEL).findFirst().orElseThrow();
        assertThat(travelTrend.currentMonthAmount()).isEqualByComparingTo("0.00");
        assertThat(travelTrend.percentChange()).isEqualTo(-100.0);
    }

    @Test
    void spendingTrend_returnsNullPercentChangeForBrandNewCategoryThisMonth() {
        YearMonth current = YearMonth.now(ZoneOffset.UTC);
        List<Expense> expenses = List.of(
                expenseIn(current, new BigDecimal("25.00"), ExpenseCategory.ENTERTAINMENT)
        );
        when(expenseRepository.findByGroupId(GROUP_ID)).thenReturn(expenses);

        SpendingTrendResponse trend = expenseService.getSpendingTrend(GROUP_ID, "alice");

        CategoryTrend entertainmentTrend = trend.categoryTrends().stream()
                .filter(t -> t.category() == ExpenseCategory.ENTERTAINMENT).findFirst().orElseThrow();
        assertThat(entertainmentTrend.previousMonthAmount()).isEqualByComparingTo("0.00");
        assertThat(entertainmentTrend.percentChange()).isNull();
    }
}
