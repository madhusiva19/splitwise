package com.splitwise.service;

import com.splitwise.dto.ExpenseDtos.CreateExpenseRequest;
import com.splitwise.dto.RecurringExpenseDtos.CreateRecurringExpenseRequest;
import com.splitwise.dto.RecurringExpenseDtos.RecurringExpenseResponse;
import com.splitwise.entity.ExpenseCategory;
import com.splitwise.entity.Group;
import com.splitwise.entity.GroupMember;
import com.splitwise.entity.NotificationType;
import com.splitwise.entity.RecurrenceFrequency;
import com.splitwise.entity.RecurringExpenseTemplate;
import com.splitwise.entity.SplitType;
import com.splitwise.entity.User;
import com.splitwise.exception.BadRequestException;
import com.splitwise.exception.ForbiddenException;
import com.splitwise.exception.ResourceNotFoundException;
import com.splitwise.repository.GroupMemberRepository;
import com.splitwise.repository.GroupRepository;
import com.splitwise.repository.RecurringExpenseTemplateRepository;
import com.splitwise.util.ValidationUtil;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionOperations;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class RecurringExpenseService {

    private static final Logger log = LoggerFactory.getLogger(RecurringExpenseService.class);

    private final RecurringExpenseTemplateRepository recurringExpenseTemplateRepository;
    private final GroupRepository groupRepository;
    private final GroupMemberRepository groupMemberRepository;
    private final ExpenseService expenseService;
    private final NotificationService notificationService;
    private final TransactionOperations transactionOperations;

    @Transactional
    public RecurringExpenseResponse createTemplate(String groupId, String creatorUserId, CreateRecurringExpenseRequest req) {
        Group group = groupRepository.findById(groupId)
                .orElseThrow(() -> new ResourceNotFoundException("Group not found"));
        List<GroupMember> members = groupMemberRepository.findByGroupId(groupId);
        ValidationUtil.requireMembership(members, creatorUserId);

        Map<String, User> memberUsersById = members.stream()
                .collect(Collectors.toMap(m -> m.getUser().getId(), GroupMember::getUser));

        for (String participantId : req.participantUserIds()) {
            if (!memberUsersById.containsKey(participantId)) {
                throw new BadRequestException("User " + participantId + " is not a member of this group");
            }
        }

        User creator = memberUsersById.get(creatorUserId);

        RecurringExpenseTemplate template = RecurringExpenseTemplate.builder()
                .group(group)
                .createdBy(creator)
                .paidBy(creator)
                .description(req.description())
                .amount(req.amount())
                .category(req.category() != null ? req.category() : ExpenseCategory.OTHER)
                .splitType(SplitType.EQUAL)
                .participantUserIds(new ArrayList<>(req.participantUserIds()))
                .frequency(req.frequency())
                .nextRunAt(computeNextRun(Instant.now(), req.frequency()))
                .active(true)
                .build();

        template = recurringExpenseTemplateRepository.save(template);

        return toResponse(template);
    }

    @Transactional(readOnly = true)
    public List<RecurringExpenseResponse> listTemplates(String groupId, String requesterUserId) {
        groupRepository.findById(groupId)
                .orElseThrow(() -> new ResourceNotFoundException("Group not found"));
        List<GroupMember> members = groupMemberRepository.findByGroupId(groupId);
        ValidationUtil.requireMembership(members, requesterUserId);

        return recurringExpenseTemplateRepository.findByGroupId(groupId).stream()
                .map(this::toResponse)
                .toList();
    }

    @Transactional
    public void deactivateTemplate(String templateId, String requesterUserId) {
        RecurringExpenseTemplate template = recurringExpenseTemplateRepository.findById(templateId)
                .orElseThrow(() -> new ResourceNotFoundException("Recurring expense not found"));

        List<GroupMember> members = groupMemberRepository.findByGroupId(template.getGroup().getId());
        ValidationUtil.requireMembership(members, requesterUserId);

        if (!template.getCreatedBy().getId().equals(requesterUserId)) {
            throw new ForbiddenException("Only the creator can deactivate this recurring expense");
        }

        template.setActive(false);
        recurringExpenseTemplateRepository.save(template);
    }

    // Deliberately not @Transactional: each template runs in its own transaction, so one bad
    // template (e.g. a participant who has since left the group) only rolls back itself. It
    // stays due and is retried on the next run instead of blocking every other group's expenses.
    public void processDueTemplates() {
        List<String> dueTemplateIds = recurringExpenseTemplateRepository.findByActiveTrueAndNextRunAtBefore(Instant.now())
                .stream()
                .map(RecurringExpenseTemplate::getId)
                .toList();

        int createdCount = 0;
        int failedCount = 0;
        for (String templateId : dueTemplateIds) {
            DueRunResult result;
            try {
                result = transactionOperations.execute(status -> runTemplate(templateId));
            } catch (Exception e) {
                failedCount++;
                log.error("Recurring expense template {} failed; it will be retried on the next run", templateId, e);
                continue;
            }
            if (result == null) continue; // deactivated or already advanced since the query ran

            createdCount++;
            notifyParticipants(result);
        }

        log.info("Recurring expense job: auto-created {} expense(s) from {} due template(s), {} failed",
                createdCount, dueTemplateIds.size(), failedCount);
    }

    // What the notifications need, captured inside the transaction so nothing lazy is touched
    // after it closes.
    private record DueRunResult(String templateId, String groupId, String paidByUserId, List<String> participantUserIds,
                                String description, String amountLabel) {}

    private DueRunResult runTemplate(String templateId) {
        RecurringExpenseTemplate template = recurringExpenseTemplateRepository.findById(templateId).orElse(null);
        // Re-checked under this transaction: the template may have been deactivated (or processed
        // by an overlapping run) between the due-query and now.
        if (template == null || !template.isActive() || template.getNextRunAt().isAfter(Instant.now())) {
            return null;
        }

        CreateExpenseRequest expenseRequest = new CreateExpenseRequest(
                template.getDescription(),
                template.getAmount(),
                template.getSplitType(),
                template.getCategory(),
                template.getParticipantUserIds(),
                null
        );
        expenseService.createExpense(template.getGroup().getId(), template.getPaidBy().getId(), expenseRequest);

        template.setNextRunAt(computeNextRun(template.getNextRunAt(), template.getFrequency(), anchorDayOf(template)));
        recurringExpenseTemplateRepository.save(template);

        return new DueRunResult(
                template.getId(),
                template.getGroup().getId(),
                template.getPaidBy().getId(),
                List.copyOf(template.getParticipantUserIds()),
                template.getDescription(),
                template.getGroup().getCurrency().getSymbol() + template.getAmount());
    }

    // Sent only after the expense has committed, so nobody is told about an expense that was
    // then rolled back. A notification failure never affects the expense itself.
    private void notifyParticipants(DueRunResult result) {
        try {
            for (String participantId : result.participantUserIds()) {
                if (!participantId.equals(result.paidByUserId())) {
                    notificationService.notify(participantId, NotificationType.RECURRING_EXPENSE_CREATED,
                            "Recurring expense auto-added: " + result.description() + " (" + result.amountLabel() + ")",
                            result.groupId());
                }
            }
        } catch (Exception e) {
            log.warn("Failed to send RECURRING_EXPENSE_CREATED notifications for template {}", result.templateId(), e);
        }
    }

    // The template's "intended" day of month is the day it was created on (its first run is one
    // month after creation). Anchoring to it stops a template made on the 31st from drifting to the
    // 28th forever after February. Falls back to the current run's day if createdAt is unknown.
    private static Integer anchorDayOf(RecurringExpenseTemplate template) {
        return template.getCreatedAt() != null
                ? template.getCreatedAt().atZone(ZoneOffset.UTC).getDayOfMonth()
                : null;
    }

    private Instant computeNextRun(Instant from, RecurrenceFrequency frequency) {
        return computeNextRun(from, frequency, null);
    }

    private Instant computeNextRun(Instant from, RecurrenceFrequency frequency, Integer anchorDay) {
        return switch (frequency) {
            case WEEKLY -> from.plus(7, ChronoUnit.DAYS);
            case MONTHLY -> {
                ZonedDateTime next = from.atZone(ZoneOffset.UTC).plusMonths(1);
                int day = anchorDay != null ? anchorDay : from.atZone(ZoneOffset.UTC).getDayOfMonth();
                yield next.withDayOfMonth(Math.min(day, next.toLocalDate().lengthOfMonth())).toInstant();
            }
        };
    }


    private RecurringExpenseResponse toResponse(RecurringExpenseTemplate template) {
        return new RecurringExpenseResponse(
                template.getId(),
                template.getGroup().getId(),
                template.getDescription(),
                template.getAmount(),
                template.getCategory(),
                template.getFrequency(),
                template.getParticipantUserIds(),
                template.getNextRunAt(),
                template.isActive(),
                template.getCreatedAt(),
                template.getCreatedBy().getId()
        );
    }
}
