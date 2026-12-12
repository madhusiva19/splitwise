package com.splitwise.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.Instant;

public class ShoppingDtos {

    public record AddShoppingItemRequest(
            @NotBlank @Size(max = 100) String name,
            @Size(max = 30) String quantity,
            // Optional: who should buy it.
            String assignedToUserId
    ) {}

    /** A null {@code assignedToUserId} means "anyone". */
    public record AssignShoppingItemRequest(String assignedToUserId) {}

    public record ShoppingItemResponse(
            String id,
            String name,
            String quantity,
            String addedByUserId,
            String addedByName,
            String assignedToUserId,
            String assignedToName,
            boolean bought,
            String boughtByName,
            Instant boughtAt,
            Instant createdAt
    ) {}
}
