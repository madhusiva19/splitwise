import { describe, it, expect } from "vitest";
import { formatAmount, formatDay, formatWhen, greeting } from "./format";

describe("formatAmount", () => {
  it("groups thousands and keeps two decimals", () => {
    expect(formatAmount(19450)).toBe("19,450.00");
    expect(formatAmount(96.666)).toBe("96.67");
    expect(formatAmount(1234567.5)).toBe("1,234,567.50");
    expect(formatAmount(0)).toBe("0.00");
  });
});

describe("formatWhen / formatDay", () => {
  const now = new Date(2026, 11, 12, 15, 0);
  it("says today and yesterday in words", () => {
    expect(formatWhen(new Date(2026, 11, 12, 9, 30).toISOString(), now)).toMatch(/^Today, /);
    expect(formatWhen(new Date(2026, 11, 11, 22, 5).toISOString(), now)).toMatch(/^Yesterday, /);
    expect(formatDay(new Date(2026, 11, 12, 1, 0).toISOString(), now)).toBe("Today");
    expect(formatDay(new Date(2026, 11, 11, 23, 0).toISOString(), now)).toBe("Yesterday");
  });
  it("shows the year only when it is not this year", () => {
    expect(formatDay(new Date(2026, 10, 3).toISOString(), now)).not.toMatch(/2026/);
    expect(formatDay(new Date(2025, 10, 3).toISOString(), now)).toMatch(/2025/);
  });
  it("copes with a bad date", () => {
    expect(formatWhen("nonsense", now)).toBe("");
  });
});

describe("greeting", () => {
  const at = (h: number) => greeting(new Date(2026, 11, 12, h, 0));
  it("follows the hour of the day", () => {
    expect(at(8)).toBe("Good morning");
    expect(at(13)).toBe("Good afternoon");
    expect(at(19)).toBe("Good evening");
    expect(at(2)).toBe("Good evening");
  });
});
