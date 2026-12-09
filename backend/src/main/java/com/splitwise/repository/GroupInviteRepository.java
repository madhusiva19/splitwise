package com.splitwise.repository;

import com.splitwise.entity.GroupInvite;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface GroupInviteRepository extends JpaRepository<GroupInvite, String> {
    Optional<GroupInvite> findByToken(String token);
    List<GroupInvite> findByGroupId(String groupId);
}
