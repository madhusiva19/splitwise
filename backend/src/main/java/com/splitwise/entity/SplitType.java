package com.splitwise.entity;

public enum SplitType {
    EQUAL,
    EXACT,
    PERCENTAGE,
    // Proportional to each participant's per-group weight (income-fair splits).
    WEIGHTED
}
