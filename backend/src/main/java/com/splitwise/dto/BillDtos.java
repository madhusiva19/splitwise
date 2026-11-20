package com.splitwise.dto;

import com.splitwise.entity.TableBillStatus;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public class BillDtos {

    public record BillItemInput(
            @NotBlank @Size(max = 255) String label,
            @NotNull @Positive BigDecimal price
    ) {}

    public record CreateBillRequest(
            @NotBlank @Size(max = 255) String title,
            // Tax / tip / service charge, split in proportion to what each person claimed.
            @PositiveOrZero BigDecimal extraAmount,
            @NotEmpty @Valid List<BillItemInput> items
    ) {}

    public record ClaimRequest(boolean claimed) {}

    public record BillClaimant(String userId, String userName) {}

    public record BillItemResponse(
            String id,
            String label,
            BigDecimal price,
            List<BillClaimant> claimants
    ) {}

    public record BillShareResponse(String userId, String userName, BigDecimal amount) {}

    // The full state of a bill. The live stream sends one of these on every change, so a
    // client never has to merge partial updates.
    public record BillResponse(
            String id,
            String groupId,
            String title,
            TableBillStatus status,
            String createdByUserId,
            String createdByName,
            BigDecimal extraAmount,
            BigDecimal itemsTotal,
            BigDecimal total,
            int unclaimedItemCount,
            // Set once finalized: the expense this bill became.
            String expenseId,
            Instant createdAt,
            List<BillItemResponse> items,
            // Live preview of what each person owes, from the current claims.
            List<BillShareResponse> shares
    ) {}
}
