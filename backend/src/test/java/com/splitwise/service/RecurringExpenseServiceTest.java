package com.splitwise.service;

import com.splitwise.dto.ExpenseDtos.CreateExpenseRequest;
import com.splitwise.entity.ExpenseCategory;
import com.splitwise.entity.Group;
import com.splitwise.entity.NotificationType;
import com.splitwise.entity.RecurrenceFrequency;
import com.splitwise.entity.RecurringExpenseTemplate;
import com.splitwise.entity.SplitType;
import com.splitwise.entity.User;
import com.splitwise.exception.BadRequestException;
import com.splitwise.repository.GroupMemberRepository;
import com.splitwise.repository.GroupRepository;
import com.splitwise.repository.RecurringExpenseTemplateRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionOperations;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

// Pure unit tests (Mockito-mocked collaborators, no Spring context, no DB). The "is it due?"
// filter lives in the repository query (findByActiveTrueAndNextRunAtBefore), so these tests
// control which templates come back as due and verify what the service does with them.
// TransactionOperations is mocked to run each callback inline, so "one transaction per template"
// shows up as one execute() call per template, and a rollback as the callback throwing.
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class RecurringExpenseServiceTest {

    @Mock private RecurringExpenseTemplateRepository recurringExpenseTemplateRepository;
    @Mock private GroupRepository groupRepository;
    @Mock private GroupMemberRepository groupMemberRepository;
    @Mock private ExpenseService expenseService;
    @Mock private NotificationService notificationService;
    @Mock private TransactionOperations transactionOperations;

    @InjectMocks
    private RecurringExpenseService recurringExpenseService;

    private static final String GROUP_ID = "group-1";

    private User payer;
    private User participant;
    private Group group;

    @BeforeEach
    void setUp() {
        payer = User.builder().id("payer").name("Payer").email("payer@example.com").build();
        participant = User.builder().id("participant").name("Participant").email("participant@example.com").build();
        group = Group.builder().id(GROUP_ID).name("Test Group").createdBy(payer).build();

        when(recurringExpenseTemplateRepository.save(any(RecurringExpenseTemplate.class)))
                .thenAnswer(inv -> inv.getArgument(0));
        doAnswer(inv -> inv.<TransactionCallback<?>>getArgument(0).doInTransaction(null))
                .when(transactionOperations).execute(any());
    }

    private RecurringExpenseTemplate template(String id, RecurrenceFrequency frequency, Instant nextRunAt) {
        return RecurringExpenseTemplate.builder()
                .id(id)
                .group(group)
                .createdBy(payer)
                .paidBy(payer)
                .description("Rent " + id)
                .amount(new BigDecimal("100.00"))
                .category(ExpenseCategory.RENT)
                .splitType(SplitType.EQUAL)
                .participantUserIds(new ArrayList<>(List.of(payer.getId(), participant.getId())))
                .frequency(frequency)
                .nextRunAt(nextRunAt)
                .active(true)
                .build();
    }

    // The service re-loads each template by id inside its own transaction, so both the due-query
    // and findById need to hand back the same instances.
    private void dueTemplates(RecurringExpenseTemplate... templates) {
        when(recurringExpenseTemplateRepository.findByActiveTrueAndNextRunAtBefore(any(Instant.class)))
                .thenReturn(List.of(templates));
        for (RecurringExpenseTemplate t : templates) {
            when(recurringExpenseTemplateRepository.findById(t.getId())).thenReturn(Optional.of(t));
        }
    }

    private static CreateExpenseRequest forTemplate(String id) {
        return argThat(req -> req != null && req.description().equals("Rent " + id));
    }

    @Test
    void processDueTemplates_createsExpenseAndAdvancesNextRunAt() {
        Instant nextRunAt = Instant.now().minus(1, ChronoUnit.MINUTES);
        RecurringExpenseTemplate rent = template("t1", RecurrenceFrequency.MONTHLY, nextRunAt);
        dueTemplates(rent);

        recurringExpenseService.processDueTemplates();

        ArgumentCaptor<CreateExpenseRequest> reqCaptor = ArgumentCaptor.forClass(CreateExpenseRequest.class);
        verify(expenseService).createExpense(eq(GROUP_ID), eq(payer.getId()), reqCaptor.capture());
        CreateExpenseRequest req = reqCaptor.getValue();
        assertThat(req.description()).isEqualTo("Rent t1");
        assertThat(req.amount()).isEqualByComparingTo("100.00");
        assertThat(req.splitType()).isEqualTo(SplitType.EQUAL);
        assertThat(req.category()).isEqualTo(ExpenseCategory.RENT);
        assertThat(req.participantUserIds()).containsExactly(payer.getId(), participant.getId());

        verify(recurringExpenseTemplateRepository).save(rent);
        assertThat(rent.getNextRunAt()).isAfter(Instant.now());
        assertThat(rent.getNextRunAt()).isEqualTo(nextRunAt.atZone(ZoneOffset.UTC).plusMonths(1).toInstant());
    }

    @Test
    void processDueTemplates_weeklyAdvancesBySevenDays() {
        Instant nextRunAt = Instant.parse("2025-03-03T09:00:00Z");
        RecurringExpenseTemplate weekly = template("t1", RecurrenceFrequency.WEEKLY, nextRunAt);
        dueTemplates(weekly);

        recurringExpenseService.processDueTemplates();

        assertThat(weekly.getNextRunAt()).isEqualTo(Instant.parse("2025-03-10T09:00:00Z"));
    }

    // ---- monthly day-of-month handling ----

    @Test
    void processDueTemplates_monthlyOn31stRollsToLastDayOfShorterMonth() {
        RecurringExpenseTemplate janToFeb = template("t1", RecurrenceFrequency.MONTHLY, Instant.parse("2025-01-31T09:00:00Z"));
        RecurringExpenseTemplate janToLeapFeb = template("t2", RecurrenceFrequency.MONTHLY, Instant.parse("2024-01-31T09:00:00Z"));
        RecurringExpenseTemplate marToApr = template("t3", RecurrenceFrequency.MONTHLY, Instant.parse("2025-03-31T09:00:00Z"));
        dueTemplates(janToFeb, janToLeapFeb, marToApr);

        recurringExpenseService.processDueTemplates();

        assertThat(janToFeb.getNextRunAt()).isEqualTo(Instant.parse("2025-02-28T09:00:00Z"));
        assertThat(janToLeapFeb.getNextRunAt()).isEqualTo(Instant.parse("2024-02-29T09:00:00Z"));
        assertThat(marToApr.getNextRunAt()).isEqualTo(Instant.parse("2025-04-30T09:00:00Z"));
    }

    @Test
    void processDueTemplates_monthlyReturnsToAnchorDayAfterShortMonth() {
        // Created on Dec 31 -> first run Jan 31 -> Feb 28 -> must go back to Mar 31, not stick on the 28th.
        RecurringExpenseTemplate rent = template("t1", RecurrenceFrequency.MONTHLY, Instant.parse("2025-02-28T09:00:00Z"));
        rent.setCreatedAt(Instant.parse("2024-12-31T09:00:00Z"));
        dueTemplates(rent);

        recurringExpenseService.processDueTemplates();

        assertThat(rent.getNextRunAt()).isEqualTo(Instant.parse("2025-03-31T09:00:00Z"));
    }

    @Test
    void processDueTemplates_monthlyAnchorOn30thHandlesFebruaryAndReturns() {
        RecurringExpenseTemplate jan = template("t1", RecurrenceFrequency.MONTHLY, Instant.parse("2025-01-30T09:00:00Z"));
        RecurringExpenseTemplate feb = template("t2", RecurrenceFrequency.MONTHLY, Instant.parse("2025-02-28T09:00:00Z"));
        jan.setCreatedAt(Instant.parse("2024-12-30T09:00:00Z"));
        feb.setCreatedAt(Instant.parse("2024-12-30T09:00:00Z"));
        dueTemplates(jan, feb);

        recurringExpenseService.processDueTemplates();

        assertThat(jan.getNextRunAt()).isEqualTo(Instant.parse("2025-02-28T09:00:00Z"));
        assertThat(feb.getNextRunAt()).isEqualTo(Instant.parse("2025-03-30T09:00:00Z"));
    }

    // ---- which templates run ----

    @Test
    void processDueTemplates_skipsTemplatesNotYetDue() {
        // A template whose nextRunAt is in the future is excluded by the repository query, which
        // the service calls with "now" as the cutoff. Nothing returned -> nothing created or saved.
        dueTemplates();
        Instant before = Instant.now();

        recurringExpenseService.processDueTemplates();

        ArgumentCaptor<Instant> cutoff = ArgumentCaptor.forClass(Instant.class);
        verify(recurringExpenseTemplateRepository).findByActiveTrueAndNextRunAtBefore(cutoff.capture());
        assertThat(cutoff.getValue()).isBetween(before, Instant.now());
        verify(expenseService, never()).createExpense(anyString(), anyString(), any());
        verify(recurringExpenseTemplateRepository, never()).save(any());
    }

    @Test
    void processDueTemplates_skipsTemplateDeactivatedAfterTheDueQuery() {
        RecurringExpenseTemplate rent = template("t1", RecurrenceFrequency.WEEKLY, Instant.parse("2025-03-03T09:00:00Z"));
        dueTemplates(rent);
        rent.setActive(false); // the re-load inside the transaction now sees it inactive

        recurringExpenseService.processDueTemplates();

        verify(expenseService, never()).createExpense(anyString(), anyString(), any());
        verify(recurringExpenseTemplateRepository, never()).save(any());
        verify(notificationService, never()).notify(anyString(), any(), anyString(), anyString());
    }

    // ---- failure isolation ----

    @Test
    void processDueTemplates_runsEachTemplateInItsOwnTransaction() {
        dueTemplates(
                template("t1", RecurrenceFrequency.WEEKLY, Instant.parse("2025-03-03T09:00:00Z")),
                template("t2", RecurrenceFrequency.WEEKLY, Instant.parse("2025-03-04T09:00:00Z")),
                template("t3", RecurrenceFrequency.WEEKLY, Instant.parse("2025-03-05T09:00:00Z")));

        recurringExpenseService.processDueTemplates();

        verify(transactionOperations, times(3)).execute(any());
    }

    @Test
    void processDueTemplates_expenseFailureOnOneTemplateDoesNotStopTheOthers() {
        RecurringExpenseTemplate first = template("t1", RecurrenceFrequency.WEEKLY, Instant.parse("2025-03-03T09:00:00Z"));
        RecurringExpenseTemplate broken = template("t2", RecurrenceFrequency.WEEKLY, Instant.parse("2025-03-04T09:00:00Z"));
        RecurringExpenseTemplate last = template("t3", RecurrenceFrequency.WEEKLY, Instant.parse("2025-03-05T09:00:00Z"));
        dueTemplates(first, broken, last);
        when(expenseService.createExpense(eq(GROUP_ID), eq(payer.getId()), forTemplate("t2")))
                .thenThrow(new BadRequestException("User participant is not a member of this group"));

        recurringExpenseService.processDueTemplates();

        verify(expenseService, times(3)).createExpense(eq(GROUP_ID), eq(payer.getId()), any());
        assertThat(first.getNextRunAt()).isEqualTo(Instant.parse("2025-03-10T09:00:00Z"));
        assertThat(last.getNextRunAt()).isEqualTo(Instant.parse("2025-03-12T09:00:00Z"));
        // The failed one is left due, so the next run retries it; the failure is counted.
        assertThat(broken.getNextRunAt()).isEqualTo(Instant.parse("2025-03-04T09:00:00Z"));
        assertThat(broken.getConsecutiveFailures()).isEqualTo(1);
        assertThat(broken.isActive()).isTrue();
        // ...and only the two that succeeded notify anyone.
        verify(notificationService, times(2)).notify(eq(participant.getId()), eq(NotificationType.RECURRING_EXPENSE_CREATED), anyString(), eq(GROUP_ID));
        verify(notificationService, never()).notify(anyString(), eq(NotificationType.RECURRING_EXPENSE_PAUSED), anyString(), anyString());
    }

    // ---- repeated failures ----

    @Test
    void processDueTemplates_pausesTemplateAfterThirdConsecutivePermanentFailure() {
        RecurringExpenseTemplate broken = template("t1", RecurrenceFrequency.WEEKLY, Instant.parse("2025-03-03T09:00:00Z"));
        broken.setConsecutiveFailures(2);
        dueTemplates(broken);
        when(expenseService.createExpense(anyString(), anyString(), any()))
                .thenThrow(new BadRequestException("User participant is not a member of this group"));

        recurringExpenseService.processDueTemplates();

        assertThat(broken.isActive()).isFalse();
        assertThat(broken.getConsecutiveFailures()).isEqualTo(3);
        assertThat(broken.getLastFailureReason()).isEqualTo("User participant is not a member of this group");
        assertThat(broken.getDeactivatedReason()).startsWith("Paused after 3 failed runs");
        ArgumentCaptor<String> message = ArgumentCaptor.forClass(String.class);
        verify(notificationService).notify(eq(payer.getId()), eq(NotificationType.RECURRING_EXPENSE_PAUSED),
                message.capture(), eq(GROUP_ID));
        assertThat(message.getValue()).contains("Rent t1").contains("not a member");
    }

    @Test
    void processDueTemplates_transientFailureIsNotCounted() {
        RecurringExpenseTemplate rent = template("t1", RecurrenceFrequency.WEEKLY, Instant.parse("2025-03-03T09:00:00Z"));
        rent.setConsecutiveFailures(2);
        dueTemplates(rent);
        when(expenseService.createExpense(anyString(), anyString(), any()))
                .thenThrow(new RuntimeException("connection reset"));

        recurringExpenseService.processDueTemplates();

        assertThat(rent.isActive()).isTrue();
        assertThat(rent.getConsecutiveFailures()).isEqualTo(2);
        verify(recurringExpenseTemplateRepository, never()).save(rent);
        verify(notificationService, never()).notify(anyString(), any(), anyString(), anyString());
    }

    @Test
    void processDueTemplates_successResetsTheFailureCount() {
        RecurringExpenseTemplate rent = template("t1", RecurrenceFrequency.WEEKLY, Instant.parse("2025-03-03T09:00:00Z"));
        rent.setConsecutiveFailures(2);
        rent.setLastFailureReason("earlier problem");
        dueTemplates(rent);

        recurringExpenseService.processDueTemplates();

        assertThat(rent.getConsecutiveFailures()).isZero();
        assertThat(rent.getLastFailureReason()).isNull();
        assertThat(rent.isActive()).isTrue();
    }

    @Test
    void permanentFailureClassification() {
        assertThat(RecurringExpenseService.isPermanentFailure(new BadRequestException("x"))).isTrue();
        assertThat(RecurringExpenseService.isPermanentFailure(new com.splitwise.exception.ForbiddenException("x"))).isTrue();
        assertThat(RecurringExpenseService.isPermanentFailure(new com.splitwise.exception.ResourceNotFoundException("x"))).isTrue();
        assertThat(RecurringExpenseService.isPermanentFailure(new IllegalStateException("x"))).isFalse();
    }

    @Test
    void processDueTemplates_noNotificationWhenTheTransactionRollsBack() {
        // Expense created, but advancing the template fails -> the whole template rolls back, so
        // nobody should be told about an expense that no longer exists.
        RecurringExpenseTemplate rent = template("t1", RecurrenceFrequency.WEEKLY, Instant.parse("2025-03-03T09:00:00Z"));
        dueTemplates(rent);
        when(recurringExpenseTemplateRepository.save(rent)).thenThrow(new RuntimeException("connection reset"));

        recurringExpenseService.processDueTemplates();

        verify(expenseService).createExpense(eq(GROUP_ID), eq(payer.getId()), any());
        verify(notificationService, never()).notify(anyString(), any(), anyString(), anyString());
    }

    // ---- notifications ----

    @Test
    void processDueTemplates_notifiesNonPayerParticipantsOnly() {
        dueTemplates(template("t1", RecurrenceFrequency.WEEKLY, Instant.parse("2025-03-03T09:00:00Z")));

        recurringExpenseService.processDueTemplates();

        verify(notificationService).notify(eq(participant.getId()), eq(NotificationType.RECURRING_EXPENSE_CREATED), anyString(), eq(GROUP_ID));
        verify(notificationService, never()).notify(eq(payer.getId()), any(), anyString(), anyString());
    }

    @Test
    void processDueTemplates_notificationFailureDoesNotStopProcessing() {
        RecurringExpenseTemplate first = template("t1", RecurrenceFrequency.WEEKLY, Instant.parse("2025-03-03T09:00:00Z"));
        RecurringExpenseTemplate second = template("t2", RecurrenceFrequency.WEEKLY, Instant.parse("2025-03-04T09:00:00Z"));
        dueTemplates(first, second);
        doThrow(new RuntimeException("SSE down"))
                .when(notificationService).notify(anyString(), any(), anyString(), anyString());

        recurringExpenseService.processDueTemplates();

        verify(expenseService, times(2)).createExpense(eq(GROUP_ID), eq(payer.getId()), any());
        assertThat(first.getNextRunAt()).isEqualTo(Instant.parse("2025-03-10T09:00:00Z"));
        assertThat(second.getNextRunAt()).isEqualTo(Instant.parse("2025-03-11T09:00:00Z"));
    }
}
