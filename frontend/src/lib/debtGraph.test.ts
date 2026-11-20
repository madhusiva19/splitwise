import { describe, expect, it } from "vitest";
import { computePairwiseDebts } from "./debtGraph";
import { ExpenseResponse, SettlementResponse } from "./expenses";

function expense(paidBy: string, shares: Record<string, number>): ExpenseResponse {
  const amount = Object.values(shares).reduce((a, b) => a + b, 0);
  return {
    id: Math.random().toString(),
    groupId: "g",
    description: "x",
    amount,
    splitType: "EXACT",
    category: "OTHER",
    paidByUserId: paidBy,
    paidByName: paidBy,
    createdAt: "",
    hasReceipt: false,
    shares: Object.entries(shares).map(([userId, shareAmount]) => ({
      userId,
      userName: userId,
      shareAmount,
      status: "CONFIRMED" as const,
      disputeReason: null,
    })),
  };
}

function settlement(from: string, to: string, amount: number): SettlementResponse {
  return { id: "s", groupId: "g", fromUserId: from, fromUserName: from, toUserId: to, toUserName: to, amount, settledAt: "" };
}

describe("computePairwiseDebts", () => {
  it("makes each participant owe the payer their share", () => {
    const debts = computePairwiseDebts([expense("a", { a: 10, b: 10, c: 10 })], []);
    expect(debts).toEqual([
      { fromUserId: "b", toUserId: "a", amount: 10 },
      { fromUserId: "c", toUserId: "a", amount: 10 },
    ]);
  });

  it("nets debts that run both ways between a pair", () => {
    const debts = computePairwiseDebts([expense("a", { a: 0, b: 30 }), expense("b", { a: 12, b: 0 })], []);
    expect(debts).toEqual([{ fromUserId: "b", toUserId: "a", amount: 18 }]);
  });

  it("subtracts recorded settlements and drops fully settled pairs", () => {
    const debts = computePairwiseDebts(
      [expense("a", { a: 0, b: 20, c: 20 })],
      [settlement("b", "a", 20), settlement("c", "a", 5)]
    );
    expect(debts).toEqual([{ fromUserId: "c", toUserId: "a", amount: 15 }]);
  });

  it("is exact to the cent", () => {
    const debts = computePairwiseDebts([expense("a", { a: 0, b: 0.1 }), expense("a", { a: 0, b: 0.2 })], []);
    expect(debts).toEqual([{ fromUserId: "b", toUserId: "a", amount: 0.3 }]);
  });

  it("returns nothing when there are no debts", () => {
    expect(computePairwiseDebts([], [])).toEqual([]);
  });

  it("leaves out disputed shares, like the balances do", () => {
    const e = expense("a", { a: 0, b: 10, c: 10 });
    e.shares[1].status = "DISPUTED";
    expect(computePairwiseDebts([e], [])).toEqual([{ fromUserId: "c", toUserId: "a", amount: 10 }]);
  });
});
