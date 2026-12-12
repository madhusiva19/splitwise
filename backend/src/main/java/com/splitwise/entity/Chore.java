package com.splitwise.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;
import java.time.LocalDate;

@Entity
@Table(name = "chores")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Chore {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private String id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "group_id", nullable = false)
    private Group group;

    @Column(nullable = false, length = 100)
    private String title;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "assigned_to")
    private User assignedTo;

    @Column(name = "due_date")
    private LocalDate dueDate;

    @Enumerated(EnumType.STRING)
    @Column(name = "repeat_rule", nullable = false, length = 10)
    @Builder.Default
    private ChoreRepeat repeat = ChoreRepeat.NONE;

    // Hand the chore to the next member each time it is done (repeating chores only).
    @Column(nullable = false)
    private boolean rotate;

    // Only a one-off chore ends up done; a repeating one stays open with a new due date.
    @Column(nullable = false)
    private boolean done;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "created_by", nullable = false)
    private User createdBy;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @PrePersist
    public void prePersist() {
        this.createdAt = Instant.now();
    }
}
