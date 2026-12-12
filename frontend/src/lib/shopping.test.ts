import { describe, it, expect } from "vitest";
import { expenseDescriptionFor } from "./shopping";

describe("expenseDescriptionFor", () => {
  it("uses the name alone when there is no quantity", () => {
    expect(expenseDescriptionFor({ name: "Milk", quantity: null })).toBe("Milk");
  });
  it("adds the quantity in brackets", () => {
    expect(expenseDescriptionFor({ name: "Rice", quantity: "2 kg" })).toBe("Rice (2 kg)");
  });
});
