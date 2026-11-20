package com.splitwise.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

// Server-side twin of the frontend's lib/itemizedSplit.ts: all arithmetic in whole cents so the
// shares always add up exactly to the total (an EXACT split is rejected if it is off by a cent).
final class ItemizedSplitCalculator {

    private ItemizedSplitCalculator() {}

    record Item(BigDecimal price, List<String> claimantUserIds) {}

    // Per-user share in cents, in memberOrder. Users with no claims are left out.
    // Items nobody claimed are ignored here; callers decide whether that is an error.
    static Map<String, Long> computeShareCents(List<Item> items, BigDecimal extra, List<String> memberOrder) {
        Map<String, Long> subtotalByUser = new HashMap<>();
        long itemsTotalCents = 0;

        for (Item item : items) {
            if (item.claimantUserIds().isEmpty()) continue;
            long priceCents = toCents(item.price());
            itemsTotalCents += priceCents;

            // Claimants in member order, so the odd cent of an uneven split goes to the same
            // person every time instead of whoever happened to tap first.
            List<String> claimants = memberOrder.stream().filter(item.claimantUserIds()::contains).toList();
            int n = claimants.size();
            if (n == 0) continue;
            long base = priceCents / n;
            long remainder = priceCents - base * n;
            for (int i = 0; i < n; i++) {
                subtotalByUser.merge(claimants.get(i), base + (i < remainder ? 1 : 0), Long::sum);
            }
        }

        List<String> userIds = new ArrayList<>(memberOrder.stream().filter(subtotalByUser::containsKey).toList());
        Map<String, Long> result = new LinkedHashMap<>();
        if (userIds.isEmpty()) return result;

        long extraCents = extra == null ? 0 : Math.max(0, toCents(extra));
        long claimedCents = subtotalByUser.values().stream().mapToLong(Long::longValue).sum();
        long allocatedExtra = 0;
        for (int i = 0; i < userIds.size(); i++) {
            long subtotal = subtotalByUser.get(userIds.get(i));
            long extraShare;
            if (i == userIds.size() - 1) {
                extraShare = extraCents - allocatedExtra; // last person absorbs the rounding remainder
            } else {
                extraShare = Math.round((double) extraCents * subtotal / claimedCents);
                allocatedExtra += extraShare;
            }
            result.put(userIds.get(i), subtotal + extraShare);
        }
        return result;
    }

    static long toCents(BigDecimal value) {
        return value.movePointRight(2).setScale(0, RoundingMode.HALF_UP).longValueExact();
    }

    static BigDecimal fromCents(long cents) {
        return BigDecimal.valueOf(cents, 2);
    }
}
