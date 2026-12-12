package com.splitwise.dto;

import com.splitwise.entity.ChoreRepeat;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.time.LocalDate;

public class ChoreDtos {

    public record CreateChoreRequest(
            @NotBlank @Size(max = 100) String title,
            String assignedToUserId,
            LocalDate dueDate,
            ChoreRepeat repeat,
            Boolean rotate
    ) {}

    /** A null {@code assignedToUserId} means "anyone". */
    public record AssignChoreRequest(String assignedToUserId) {}

    public record ChoreResponse(
            String id,
            String title,
            String assignedToUserId,
            String assignedToName,
            LocalDate dueDate,
            ChoreRepeat repeat,
            boolean rotate,
            boolean done,
            String lastCompletedByName,
            Instant lastCompletedAt,
            Instant createdAt
    ) {}
}
