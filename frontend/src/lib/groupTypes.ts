// What a group is for. Fixed when the group is created; the backend keeps it as an enum.
export type GroupType = "FRIENDS" | "HOUSEHOLD" | "TRAVEL";

export const GROUP_TYPES: { value: GroupType; label: string; hint: string }[] = [
  { value: "FRIENDS", label: "Friends", hint: "Share expenses and settle up." },
  { value: "HOUSEHOLD", label: "Household", hint: "Flatmates or family: expenses, bills, chores, shopping." },
  { value: "TRAVEL", label: "Travel", hint: "A trip: expenses, shopping and packing." },
];

export function groupTypeLabel(type: GroupType | undefined): string {
  return GROUP_TYPES.find((t) => t.value === type)?.label ?? "Friends";
}

export function groupTypeHint(type: GroupType): string {
  return GROUP_TYPES.find((t) => t.value === type)?.hint ?? "";
}

// Which extra tabs a group shows. Expenses, balances, settle up and activity are for everyone.
// The flags are read as each new tab is built (shopping lists, chores, itinerary).
export interface GroupFeatures {
  chores: boolean;
  shopping: boolean;
  itinerary: boolean;
}

export function groupFeatures(type: GroupType | undefined): GroupFeatures {
  switch (type) {
    case "HOUSEHOLD":
      return { chores: true, shopping: true, itinerary: false };
    case "TRAVEL":
      return { chores: false, shopping: true, itinerary: true };
    default:
      return { chores: false, shopping: false, itinerary: false };
  }
}
