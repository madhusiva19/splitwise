import { apiFetch } from "./api";

export interface ShoppingItem {
  id: string;
  name: string;
  quantity: string | null;
  addedByUserId: string;
  addedByName: string;
  assignedToUserId: string | null;
  assignedToName: string | null;
  bought: boolean;
  boughtByName: string | null;
  boughtAt: string | null;
  createdAt: string;
}

const base = (groupId: string) => `/groups/${groupId}/shopping`;

export function listShoppingItems(groupId: string): Promise<ShoppingItem[]> {
  return apiFetch<ShoppingItem[]>(base(groupId));
}

export function addShoppingItem(
  groupId: string,
  name: string,
  quantity: string,
  assignedToUserId: string | null
): Promise<ShoppingItem> {
  return apiFetch<ShoppingItem>(base(groupId), {
    method: "POST",
    body: JSON.stringify({ name, quantity: quantity.trim() || null, assignedToUserId }),
  });
}

export function assignShoppingItem(groupId: string, itemId: string, assignedToUserId: string | null): Promise<ShoppingItem> {
  return apiFetch<ShoppingItem>(`${base(groupId)}/${itemId}/assignee`, {
    method: "PUT",
    body: JSON.stringify({ assignedToUserId }),
  });
}

export function markShoppingItemBought(groupId: string, itemId: string): Promise<ShoppingItem> {
  return apiFetch<ShoppingItem>(`${base(groupId)}/${itemId}/bought`, { method: "POST" });
}

export function reopenShoppingItem(groupId: string, itemId: string): Promise<ShoppingItem> {
  return apiFetch<ShoppingItem>(`${base(groupId)}/${itemId}/reopen`, { method: "POST" });
}

export function deleteShoppingItem(groupId: string, itemId: string): Promise<void> {
  return apiFetch<void>(`${base(groupId)}/${itemId}`, { method: "DELETE" });
}

/** What the "add as expense" shortcut puts in the description, e.g. "Milk (2 L)". */
export function expenseDescriptionFor(item: Pick<ShoppingItem, "name" | "quantity">): string {
  return item.quantity ? `${item.name} (${item.quantity})` : item.name;
}
