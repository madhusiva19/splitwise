package com.splitwise.repository;

import com.splitwise.entity.ShoppingItem;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface ShoppingItemRepository extends JpaRepository<ShoppingItem, String> {
    List<ShoppingItem> findByGroupIdOrderByCreatedAtDesc(String groupId);
}
