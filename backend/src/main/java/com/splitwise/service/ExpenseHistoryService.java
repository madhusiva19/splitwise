package com.splitwise.service;

import com.splitwise.dto.ExpenseDtos.ExpenseHistoryResponse;
import com.splitwise.entity.Expense;
import com.splitwise.entity.ExpenseHistory;
import com.splitwise.entity.ExpenseHistoryAction;
import com.splitwise.entity.User;
import com.splitwise.repository.ExpenseHistoryRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
@RequiredArgsConstructor
public class ExpenseHistoryService {

    private static final int MAX_SUMMARY = 1000;

    private final ExpenseHistoryRepository expenseHistoryRepository;

    // Joins the caller's transaction, so a change and its history line are saved (or rolled back) together.
    public void record(Expense expense, User actor, ExpenseHistoryAction action, String summary) {
        String text = summary.length() > MAX_SUMMARY ? summary.substring(0, MAX_SUMMARY - 1) + "…" : summary;
        expenseHistoryRepository.save(ExpenseHistory.builder()
                .expense(expense)
                .actor(actor)
                .action(action)
                .summary(text)
                .build());
    }

    public List<ExpenseHistoryResponse> list(String expenseId) {
        return expenseHistoryRepository.findByExpenseIdOrderByCreatedAtAsc(expenseId).stream()
                .map(h -> new ExpenseHistoryResponse(
                        h.getId(), h.getAction(), h.getActor().getId(), h.getActor().getName(),
                        h.getSummary(), h.getCreatedAt()))
                .toList();
    }
}
