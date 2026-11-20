package com.splitwise.repository;

import com.splitwise.entity.ExpenseHistory;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface ExpenseHistoryRepository extends JpaRepository<ExpenseHistory, String> {
    List<ExpenseHistory> findByExpenseIdOrderByCreatedAtAsc(String expenseId);

    List<ExpenseHistory> findByExpenseIdIn(List<String> expenseIds);
}
