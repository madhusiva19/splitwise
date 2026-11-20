package com.splitwise.repository;

import com.splitwise.entity.TableBill;
import com.splitwise.entity.TableBillStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface TableBillRepository extends JpaRepository<TableBill, String> {
    List<TableBill> findByGroupId(String groupId);
    List<TableBill> findByGroupIdAndStatusOrderByCreatedAtDesc(String groupId, TableBillStatus status);
}
