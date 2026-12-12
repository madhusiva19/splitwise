package com.splitwise.repository;

import com.splitwise.entity.Chore;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface ChoreRepository extends JpaRepository<Chore, String> {
    List<Chore> findByGroupId(String groupId);
}
