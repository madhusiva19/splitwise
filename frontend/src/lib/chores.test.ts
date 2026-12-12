import { describe, it, expect } from "vitest";
import { Chore, daysUntil, dueLabel, isOverdue, sortOpenChores, todayLocal } from "./chores";

const chore = (title: string, dueDate: string | null): Chore => ({
  id: title, title, assignedToUserId: null, assignedToName: null, dueDate, repeat: "NONE",
  rotate: false, done: false, lastCompletedByName: null, lastCompletedAt: null, createdAt: "",
});

describe("chore dates", () => {
  it("formats today from the local calendar", () => {
    expect(todayLocal(new Date(2026, 11, 5, 23, 59))).toBe("2026-12-05");
  });

  it("counts whole days, across month and year ends", () => {
    expect(daysUntil("2026-12-12", "2026-12-11")).toBe(1);
    expect(daysUntil("2027-01-01", "2026-12-31")).toBe(1);
    expect(daysUntil("2026-12-08", "2026-12-11")).toBe(-3);
  });

  it("labels how urgent a chore is", () => {
    const today = "2026-12-11";
    expect(dueLabel(null, today)).toBe("No date");
    expect(dueLabel("2026-12-11", today)).toBe("Due today");
    expect(dueLabel("2026-12-12", today)).toBe("Due tomorrow");
    expect(dueLabel("2026-12-10", today)).toBe("Overdue by 1 day");
    expect(dueLabel("2026-12-08", today)).toBe("Overdue by 3 days");
  });

  it("only calls a past date overdue", () => {
    expect(isOverdue("2026-12-10", "2026-12-11")).toBe(true);
    expect(isOverdue("2026-12-11", "2026-12-11")).toBe(false);
    expect(isOverdue(null, "2026-12-11")).toBe(false);
  });

  it("puts the most urgent first and undated last", () => {
    const sorted = sortOpenChores([chore("c", null), chore("b", "2026-12-14"), chore("a", "2026-12-09")]);
    expect(sorted.map((c) => c.title)).toEqual(["a", "b", "c"]);
  });
});
