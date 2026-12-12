import { describe, it, expect } from "vitest";
import { GROUP_TYPES, groupFeatures, groupTypeLabel } from "./groupTypes";

describe("group types", () => {
  it("offers Friends first, so it is the default", () => {
    expect(GROUP_TYPES.map((t) => t.value)).toEqual(["FRIENDS", "HOUSEHOLD", "TRAVEL"]);
  });

  it("names a type, and treats a missing one (an older response) as Friends", () => {
    expect(groupTypeLabel("HOUSEHOLD")).toBe("Household");
    expect(groupTypeLabel(undefined)).toBe("Friends");
  });

  it("switches extra tabs on per type", () => {
    expect(groupFeatures("FRIENDS")).toEqual({ chores: false, shopping: false, itinerary: false });
    expect(groupFeatures("HOUSEHOLD")).toEqual({ chores: true, shopping: true, itinerary: false });
    expect(groupFeatures("TRAVEL")).toEqual({ chores: false, shopping: true, itinerary: true });
    expect(groupFeatures(undefined)).toEqual(groupFeatures("FRIENDS"));
  });
});
