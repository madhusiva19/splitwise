package com.splitwise.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;
import java.time.LocalDate;

@Entity
@Table(name = "chore_completions")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ChoreCompletion {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private String id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "chore_id", nullable = false)
    private Chore chore;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "completed_by", nullable = false)
    private User completedBy;

    @Column(name = "completed_at", nullable = false)
    private Instant completedAt;

    // The due date this completion was for, so "on time or late" can be told later.
    @Column(name = "due_date")
    private LocalDate dueDate;
}
