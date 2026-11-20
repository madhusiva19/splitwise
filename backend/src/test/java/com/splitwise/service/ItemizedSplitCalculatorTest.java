package com.splitwise.service;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ItemizedSplitCalculatorTest {

    private static final List<String> ORDER = List.of("a", "b", "c");

    @Test
    void soleClaimantPaysTheWholeItem() {
        var shares = ItemizedSplitCalculator.computeShareCents(
                List.of(new ItemizedSplitCalculator.Item(new BigDecimal("12.50"), List.of("b"))),
                BigDecimal.ZERO, ORDER);

        assertEquals(Map.of("b", 1250L), shares);
    }

    @Test
    void unevenSplitGivesTheOddCentToTheFirstMemberInOrder() {
        // 0.10 between three people: 4 + 3 + 3 cents, regardless of claim order.
        var shares = ItemizedSplitCalculator.computeShareCents(
                List.of(new ItemizedSplitCalculator.Item(new BigDecimal("0.10"), List.of("c", "b", "a"))),
                BigDecimal.ZERO, ORDER);

        assertEquals(4L, shares.get("a"));
        assertEquals(3L, shares.get("b"));
        assertEquals(3L, shares.get("c"));
    }

    @Test
    void extraIsSplitProportionallyAndSharesAddUpExactly() {
        // a claims 30.00, b claims 10.00, plus 10.00 tip: a pays 37.50, b pays 12.50.
        var shares = ItemizedSplitCalculator.computeShareCents(
                List.of(
                        new ItemizedSplitCalculator.Item(new BigDecimal("30.00"), List.of("a")),
                        new ItemizedSplitCalculator.Item(new BigDecimal("10.00"), List.of("b"))),
                new BigDecimal("10.00"), ORDER);

        assertEquals(3750L, shares.get("a"));
        assertEquals(1250L, shares.get("b"));
    }

    @Test
    void sharesAlwaysSumToItemsPlusExtraEvenWhenRoundingIsAwkward() {
        var shares = ItemizedSplitCalculator.computeShareCents(
                List.of(
                        new ItemizedSplitCalculator.Item(new BigDecimal("3.33"), List.of("a")),
                        new ItemizedSplitCalculator.Item(new BigDecimal("3.33"), List.of("b")),
                        new ItemizedSplitCalculator.Item(new BigDecimal("3.34"), List.of("c"))),
                new BigDecimal("1.00"), ORDER);

        assertEquals(1100L, shares.values().stream().mapToLong(Long::longValue).sum());
    }

    @Test
    void unclaimedItemsAreIgnoredAndNobodyClaimingGivesNoShares() {
        var shares = ItemizedSplitCalculator.computeShareCents(
                List.of(new ItemizedSplitCalculator.Item(new BigDecimal("5.00"), List.of())),
                new BigDecimal("1.00"), ORDER);

        assertTrue(shares.isEmpty());
    }
}
