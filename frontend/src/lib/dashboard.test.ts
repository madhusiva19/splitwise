import { describe, it, expect } from "vitest";
import { choreSummary, expenseAttention, monthSpending, myMoney, shoppingSummary } from "./dashboard";
import type { BalanceResponse, ExpenseResponse, SettlementSuggestion } from "./expenses";
import type { Chore } from "./chores";
import type { ShoppingItem } from "./shopping";

const expense = (over: Partial<ExpenseResponse> & { shares?: ExpenseResponse["shares"] }): ExpenseResponse => ({
  id: "e", groupId: "g", description: "x", amount: 100, splitType: "EQUAL", category: "OTHER",
  paidByUserId: "a", paidByName: "Anna", createdAt: "2026-12-05T10:00:00Z", hasReceipt: false, shares: [], ...over,
});
const share = (userId: string, status: "PENDING" | "CONFIRMED" | "DISPUTED") => ({
  userId, userName: userId, shareAmount: 10, status, disputeReason: null,
});

describe("myMoney", () => {
  const balances = [
    { userId: "a", userName: "Anna", netBalance: -290, disputedAmount: 0 },
    { userId: "m", userName: "Madhu", netBalance: 96.67, disputedAmount: 0 },
  ] as BalanceResponse[];
  const plan: SettlementSuggestion[] = [
    { fromUserId: "a", fromUserName: "Anna", toUserId: "m", toUserName: "Madhu", amount: 96.67 },
    { fromUserId: "a", fromUserName: "Anna", toUserId: "p", toUserName: "Push", amount: 193.33 },
  ];
  it("finds what you owe and who you pay", () => {
    const r = myMoney(balances, plan, "a");
    expect(r.net).toBe(-290);
    expect(r.toPay).toHaveLength(2);
    expect(r.toReceive).toHaveLength(0);
  });
  it("finds what you are owed", () => {
    const r = myMoney(balances, plan, "m");
    expect(r.net).toBe(96.67);
    expect(r.toReceive.map((s) => s.fromUserName)).toEqual(["Anna"]);
  });
  it("treats an unknown person as settled", () => {
    expect(myMoney(balances, plan, "zed").net).toBe(0);
  });
});

describe("monthSpending", () => {
  const now = new Date(2026, 11, 20);
  it("counts only this month and ranks who paid most", () => {
    const r = monthSpending(
      [
        expense({ amount: 100, paidByUserId: "a", paidByName: "Anna", createdAt: new Date(2026, 11, 2).toISOString() }),
        expense({ amount: 300, paidByUserId: "m", paidByName: "Madhu", createdAt: new Date(2026, 11, 9).toISOString() }),
        expense({ amount: 50, paidByUserId: "a", paidByName: "Anna", createdAt: new Date(2026, 11, 15).toISOString() }),
        expense({ amount: 999, createdAt: new Date(2026, 10, 28).toISOString() }),
      ],
      now
    );
    expect(r.total).toBe(450);
    expect(r.count).toBe(3);
    expect(r.byPayer.map((p) => [p.name, p.amount])).toEqual([["Madhu", 300], ["Anna", 150]]);
  });
  it("is empty with no expenses", () => {
    expect(monthSpending([], now)).toEqual({ total: 0, count: 0, byPayer: [] });
  });
});

describe("expenseAttention", () => {
  it("counts what waits for you and what was disputed on yours", () => {
    const list = [
      expense({ id: "1", paidByUserId: "a", shares: [share("m", "PENDING"), share("a", "CONFIRMED")] }),
      expense({ id: "2", paidByUserId: "a", shares: [share("m", "CONFIRMED")] }),
      expense({ id: "3", paidByUserId: "m", shares: [share("a", "DISPUTED"), share("m", "CONFIRMED")] }),
      expense({ id: "4", paidByUserId: "m", shares: [share("m", "PENDING")] }),
    ];
    expect(expenseAttention(list, "m")).toEqual({ toConfirm: 1, disputedOnYours: 1 });
  });
});

describe("choreSummary", () => {
  const chore = (id: string, who: string | null, due: string | null, done = false): Chore => ({
    id, title: id, assignedToUserId: who, assignedToName: who, dueDate: due, repeat: "NONE",
    rotate: false, done, lastCompletedByName: null, lastCompletedAt: null, createdAt: "",
  });
  it("tells overdue and due-today apart, and ignores finished chores", () => {
    const r = choreSummary(
      [
        chore("a", "m", "2026-12-09"),
        chore("b", "x", "2026-12-10"),
        chore("c", "m", "2026-12-11"),
        chore("d", "m", "2026-12-20"),
        chore("e", "m", "2026-12-01", true),
        chore("f", null, null),
      ],
      "m",
      "2026-12-11"
    );
    expect(r).toEqual({ open: 5, overdue: 2, overdueMine: 1, dueTodayMine: 1 });
  });
});

describe("shoppingSummary", () => {
  const item = (id: string, who: string | null, bought = false) =>
    ({ id, assignedToUserId: who, bought }) as ShoppingItem;
  it("counts open items and the ones for you", () => {
    expect(shoppingSummary([item("1", "m"), item("2", "x"), item("3", "m", true), item("4", null)], "m"))
      .toEqual({ open: 3, mine: 1 });
  });
});
