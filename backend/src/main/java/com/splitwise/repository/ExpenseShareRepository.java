package com.splitwise.repository;

import com.splitwise.entity.ExpenseShare;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface ExpenseShareRepository extends JpaRepository<ExpenseShare, String> {

    // Used by the balance calculator: all shares for every expense in a group
    // Deleted expenses are left out, so their shares stop counting towards balances.
    @Query("select s from ExpenseShare s where s.expense.group.id = :groupId and s.expense.deletedAt is null")
    List<ExpenseShare> findByExpense_Group_Id(@Param("groupId") String groupId);

    List<ExpenseShare> findByUserId(String userId);
}
