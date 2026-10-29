import { describe, expect, it } from "vitest";
import { computeItemizedShares, ItemizedResult, LineItemInput } from "./itemizedSplit";

const item = (price: string, ...assignedUserIds: string[]): LineItemInput => ({ price, assignedUserIds });

const cents = (n: number) => Math.round(n * 100);

// The backend rejects an EXACT split unless the shares sum to the total exactly, so every
// non-null result has to satisfy this.
function expectSharesSumToTotal(result: ItemizedResult | null) {
  expect(result).not.toBeNull();
  const shareCents = result!.shares.reduce((sum, s) => sum + cents(s.amount), 0);
  expect(shareCents).toBe(cents(result!.amount));
}

describe("computeItemizedShares", () => {
  describe("returns null when there is nothing to split", () => {
    it("has no items", () => {
      expect(computeItemizedShares([], "", ["a"])).toBeNull();
    });

    it("has items with no one assigned", () => {
      expect(computeItemizedShares([item("10.00")], "", ["a"])).toBeNull();
    });

    it("has only zero, negative or non-numeric prices", () => {
      const items = [item("0", "a"), item("-5", "a"), item("abc", "a"), item("", "a")];
      expect(computeItemizedShares(items, "2.00", ["a"])).toBeNull();
    });
  });

  it("gives a single person the whole of their item", () => {
    expect(computeItemizedShares([item("12.50", "a")], "", ["a"])).toEqual({
      amount: 12.5,
      shares: [{ userId: "a", amount: 12.5 }],
    });
  });

  it("sums each person's items", () => {
    const result = computeItemizedShares([item("4.00", "a"), item("6.00", "b"), item("2.50", "a")], "", ["a", "b"]);
    expect(result).toEqual({
      amount: 12.5,
      shares: [
        { userId: "a", amount: 6.5 },
        { userId: "b", amount: 6 },
      ],
    });
  });

  it("gives the leftover cent of an unevenly shared item to the first assignees", () => {
    // 10 cents across 3 people: 4 + 3 + 3.
    const result = computeItemizedShares([item("0.10", "a", "b", "c")], "", ["a", "b", "c"]);
    expect(result!.shares).toEqual([
      { userId: "a", amount: 0.04 },
      { userId: "b", amount: 0.03 },
      { userId: "c", amount: 0.03 },
    ]);
    expectSharesSumToTotal(result);
  });

  it("avoids floating-point drift (0.10 + 0.20 is exactly 0.30)", () => {
    const result = computeItemizedShares([item("0.10", "a"), item("0.20", "a")], "", ["a"]);
    expect(result!.amount).toBe(0.3);
    expect(result!.shares[0].amount).toBe(0.3);
  });

  describe("extra (tax / tip)", () => {
    it("is split in proportion to each person's subtotal", () => {
      const result = computeItemizedShares([item("10.00", "a"), item("20.00", "b")], "3.00", ["a", "b"]);
      expect(result).toEqual({
        amount: 33,
        shares: [
          { userId: "a", amount: 11 },
          { userId: "b", amount: 22 },
        ],
      });
    });

    it("puts the rounding remainder on the last person in member order", () => {
      // 10 cents over three equal subtotals: 3 + 3 + 4.
      const items = [item("1.00", "a"), item("1.00", "b"), item("1.00", "c")];
      const result = computeItemizedShares(items, "0.10", ["a", "b", "c"]);
      expect(result!.shares).toEqual([
        { userId: "a", amount: 1.03 },
        { userId: "b", amount: 1.03 },
        { userId: "c", amount: 1.04 },
      ]);
      expect(result!.amount).toBe(3.1);
      expectSharesSumToTotal(result);
    });

    it("orders shares by member order, not by the order items were entered", () => {
      const items = [item("1.00", "a"), item("1.00", "b"), item("1.00", "c")];
      const result = computeItemizedShares(items, "0.10", ["c", "a", "b"]);
      expect(result!.shares.map((s) => s.userId)).toEqual(["c", "a", "b"]);
      expect(result!.shares[2]).toEqual({ userId: "b", amount: 1.04 });
    });

    it("ignores a negative or non-numeric extra", () => {
      for (const extra of ["-5", "abc", ""]) {
        expect(computeItemizedShares([item("8.00", "a")], extra, ["a"])).toEqual({
          amount: 8,
          shares: [{ userId: "a", amount: 8 }],
        });
      }
    });
  });

  it("always produces shares that sum exactly to the total", () => {
    const members = ["a", "b", "c", "d"];
    const cases: [LineItemInput[], string][] = [
      [[item("0.01", "a", "b", "c")], "0.01"],
      [[item("9.99", "a", "b", "c"), item("0.07", "d")], "1.13"],
      [[item("33.33", "a", "b"), item("0.33", "b", "c", "d"), item("100", "d")], "17.77"],
      [[item("1.10", "a"), item("2.20", "b"), item("3.30", "c")], "0.99"],
      [[item("0.05", "a", "b", "c", "d")], "0.03"],
    ];
    for (const [items, extra] of cases) {
      expectSharesSumToTotal(computeItemizedShares(items, extra, members));
    }
  });
});
