import { describe, expect, it } from "vitest";
import { isSettled, totalsByCurrency } from "./homeSummary";
import type { GroupSummaryResponse } from "./groups";

function group(over: Partial<GroupSummaryResponse>): GroupSummaryResponse {
  return {
    id: "g",
    name: "G",
    memberCount: 2,
    createdAt: "2026-12-01T00:00:00Z",
    currency: "LKR",
    currencySymbol: "Rs.",
    groupType: "FRIENDS",
    yourBalance: 0,
    memberNames: [],
    ...over,
  };
}

describe("totalsByCurrency", () => {
  it("adds what you are owed and what you owe separately", () => {
    const t = totalsByCurrency([group({ yourBalance: 100 }), group({ yourBalance: 50 }), group({ yourBalance: -30 })]);
    expect(t).toEqual([{ currency: "LKR", symbol: "Rs.", owed: 150, owe: 30 }]);
  });

  it("keeps currencies apart", () => {
    const t = totalsByCurrency([
      group({ yourBalance: 100 }),
      group({ currency: "USD", currencySymbol: "$", yourBalance: -5 }),
    ]);
    expect(t).toHaveLength(2);
    expect(t.find((x) => x.currency === "USD")).toMatchObject({ owe: 5, owed: 0 });
  });

  it("ignores settled groups", () => {
    expect(totalsByCurrency([group({ yourBalance: 0 }), group({ yourBalance: 0.001 })])).toEqual([]);
  });
});

describe("isSettled", () => {
  it("treats rounding dust as settled", () => {
    expect(isSettled(0.004)).toBe(true);
    expect(isSettled(-0.004)).toBe(true);
    expect(isSettled(0.01)).toBe(false);
  });
});
