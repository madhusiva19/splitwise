import { describe, expect, it } from "vitest";
import { computeWeightedShares } from "./weightedSplit";

describe("computeWeightedShares", () => {
  it("splits in proportion to weight", () => {
    const shares = computeWeightedShares(1000, [
      { userId: "a", weight: 60 },
      { userId: "b", weight: 40 },
    ]);
    expect(shares?.get("a")).toBe(600);
    expect(shares?.get("b")).toBe(400);
  });

  it("gives leftover cents to the first participants so the total is exact", () => {
    const shares = computeWeightedShares(100, [
      { userId: "a", weight: 1 },
      { userId: "b", weight: 1 },
      { userId: "c", weight: 1 },
    ]);
    expect([...shares!.values()]).toEqual([33.34, 33.33, 33.33]);
  });

  it("handles decimal weights without float drift", () => {
    const shares = computeWeightedShares(10, [
      { userId: "a", weight: 0.1 },
      { userId: "b", weight: 0.2 },
    ]);
    const total = [...shares!.values()].reduce((a, b) => a + Math.round(b * 100), 0);
    expect(total).toBe(1000);
  });

  it("returns null when there is nothing to split", () => {
    expect(computeWeightedShares(0, [{ userId: "a", weight: 1 }])).toBeNull();
    expect(computeWeightedShares(10, [])).toBeNull();
  });
});
