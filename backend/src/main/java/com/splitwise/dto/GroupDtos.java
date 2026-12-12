package com.splitwise.dto;

import com.splitwise.entity.Currency;
import com.splitwise.entity.GroupType;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public class GroupDtos {

    public record CreateGroupRequest(
            @NotBlank String name,
            // Optional — defaults to LKR. Fixed at creation; there's no currency-change endpoint,
            // since existing expenses would already be in the original currency.
            Currency currency,
            // Optional: defaults to FRIENDS. Fixed at creation.
            GroupType groupType
    ) {}

    public record AddMemberRequest(
            @Email @NotBlank String email
    ) {}

    public record MemberResponse(
            String userId,
            String name,
            String email,
            // Relative share for WEIGHTED (income-fair) splits; 1 for everyone by default.
            BigDecimal weight
    ) {}

    public record MemberWeightInput(
            @NotBlank String userId,
            @NotNull @DecimalMin("0.01") @DecimalMax("999999.99") BigDecimal weight
    ) {}

    public record UpdateWeightsRequest(
            @NotEmpty @Valid List<MemberWeightInput> weights
    ) {}

    public record GroupResponse(
            String id,
            String name,
            String createdByUserId,
            String createdByName,
            Instant createdAt,
            Currency currency,
            String currencySymbol,
            GroupType groupType,
            List<MemberResponse> members
    ) {}

    public record GroupSummaryResponse(
            String id,
            String name,
            int memberCount,
            Instant createdAt,
            Currency currency,
            String currencySymbol,
            GroupType groupType,
            /** The caller's net position in this group: positive = owed, negative = owes. */
            java.math.BigDecimal yourBalance,
            List<String> memberNames
    ) {}

    /** The shareable join link for a group. {@code token} goes in the URL: /join/{token}. */
    public record InviteLinkResponse(String token, Instant expiresAt) {}

    /** What anyone holding the link may see before signing in. */
    public record InvitePreviewResponse(
            String groupName,
            String invitedByName,
            int memberCount,
            boolean alreadyMember
    ) {}

    public record JoinGroupResponse(String groupId, String groupName, boolean alreadyMember) {}
}
