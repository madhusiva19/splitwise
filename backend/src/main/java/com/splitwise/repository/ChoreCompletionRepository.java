package com.splitwise.repository;

import com.splitwise.entity.ChoreCompletion;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface ChoreCompletionRepository extends JpaRepository<ChoreCompletion, String> {
    List<ChoreCompletion> findByChoreIdIn(List<String> choreIds);
    List<ChoreCompletion> findByChoreIdOrderByCompletedAtDesc(String choreId);
}
