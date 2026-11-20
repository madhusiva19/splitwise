package com.splitwise.repository;

import com.splitwise.entity.Expense;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface ExpenseRepository extends JpaRepository<Expense, String> {

    // Active expenses only: everything that feeds balances, lists and reports goes through this.
    @Query("select e from Expense e where e.group.id = :groupId and e.deletedAt is null")
    List<Expense> findByGroupId(@Param("groupId") String groupId);

    // Only for removing a whole group, which has to take the soft-deleted rows with it.
    @Query("select e from Expense e where e.group.id = :groupId")
    List<Expense> findByGroupIdIncludingDeleted(@Param("groupId") String groupId);

    @Query("select e from Expense e where e.group.id = :groupId and e.deletedAt is not null order by e.deletedAt desc")
    List<Expense> findDeletedByGroupId(@Param("groupId") String groupId);
}
