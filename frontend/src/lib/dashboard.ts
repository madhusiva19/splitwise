import type { BalanceResponse, ExpenseResponse, SettlementSuggestion } from "./expenses";
import type { Chore } from "./chores";
import { daysUntil } from "./chores";
import type { ShoppingItem } from "./shopping";

// Pure helpers behind the group's Overview tab. Money amounts are in the group's currency.

export interface MyMoney {
  /** Positive: you are owed. Negative: you owe. */
  net: number;
  /** What you should pay, from the simplified settlement plan. */
  toPay: SettlementSuggestion[];
  /** What others should pay you. */
  toReceive: SettlementSuggestion[];
}

export function myMoney(
  balances: BalanceResponse[],
  suggestions: SettlementSuggestion[],
  userId: string
): MyMoney {
  return {
    net: balances.find((b) => b.userId === userId)?.netBalance ?? 0,
    toPay: suggestions.filter((s) => s.fromUserId === userId),
    toReceive: suggestions.filter((s) => s.toUserId === userId),
  };
}

export interface MonthSpending {
  total: number;
  count: number;
  /** Who fronted the money this month, biggest first. */
  byPayer: { userId: string; name: string; amount: number }[];
}

/** Expenses added in the same calendar month as {@code now}. */
export function monthSpending(expenses: ExpenseResponse[], now: Date = new Date()): MonthSpending {
  const inMonth = expenses.filter((e) => {
    const d = new Date(e.createdAt);
    return d.getFullYear() === now.getFullYear() && d.getMonth() === now.getMonth();
  });
  const byPayer = new Map<string, { userId: string; name: string; amount: number }>();
  for (const e of inMonth) {
    const row = byPayer.get(e.paidByUserId) ?? { userId: e.paidByUserId, name: e.paidByName, amount: 0 };
    row.amount += e.amount;
    byPayer.set(e.paidByUserId, row);
  }
  return {
    total: inMonth.reduce((sum, e) => sum + e.amount, 0),
    count: inMonth.length,
    byPayer: [...byPayer.values()].sort((a, b) => b.amount - a.amount),
  };
}

export interface ExpenseAttention {
  /** Expenses someone else paid that are waiting for you to say "looks right". */
  toConfirm: number;
  /** Expenses you paid where somebody disputed their share. */
  disputedOnYours: number;
}

export function expenseAttention(expenses: ExpenseResponse[], userId: string): ExpenseAttention {
  let toConfirm = 0;
  let disputedOnYours = 0;
  for (const e of expenses) {
    if (e.paidByUserId !== userId && e.shares.some((s) => s.userId === userId && s.status === "PENDING")) {
      toConfirm += 1;
    }
    if (e.paidByUserId === userId && e.shares.some((s) => s.status === "DISPUTED")) {
      disputedOnYours += 1;
    }
  }
  return { toConfirm, disputedOnYours };
}

export interface ChoreSummary {
  open: number;
  overdue: number;
  overdueMine: number;
  dueTodayMine: number;
}

export function choreSummary(chores: Chore[], userId: string, today: string): ChoreSummary {
  const open = chores.filter((c) => !c.done);
  const overdue = open.filter((c) => c.dueDate !== null && daysUntil(c.dueDate, today) < 0);
  return {
    open: open.length,
    overdue: overdue.length,
    overdueMine: overdue.filter((c) => c.assignedToUserId === userId).length,
    dueTodayMine: open.filter(
      (c) => c.assignedToUserId === userId && c.dueDate !== null && daysUntil(c.dueDate, today) === 0
    ).length,
  };
}

export interface ShoppingSummary {
  open: number;
  mine: number;
}

export function shoppingSummary(items: ShoppingItem[], userId: string): ShoppingSummary {
  const open = items.filter((i) => !i.bought);
  return { open: open.length, mine: open.filter((i) => i.assignedToUserId === userId).length };
}
