import { apiFetch } from "./api";
import { subscribeToSse } from "./sse";

export type BillStatus = "OPEN" | "FINALIZED" | "CANCELLED";

export interface BillClaimant {
  userId: string;
  userName: string;
}

export interface BillItem {
  id: string;
  label: string;
  price: number;
  claimants: BillClaimant[];
}

export interface BillShare {
  userId: string;
  userName: string;
  amount: number;
}

export interface BillResponse {
  id: string;
  groupId: string;
  title: string;
  status: BillStatus;
  createdByUserId: string;
  createdByName: string;
  extraAmount: number;
  itemsTotal: number;
  total: number;
  unclaimedItemCount: number;
  expenseId: string | null;
  createdAt: string;
  items: BillItem[];
  shares: BillShare[];
}

export interface BillItemInput {
  label: string;
  price: number;
}

export interface CreateBillRequest {
  title: string;
  extraAmount?: number;
  items: BillItemInput[];
}

export function createBill(groupId: string, req: CreateBillRequest): Promise<BillResponse> {
  return apiFetch<BillResponse>(`/groups/${groupId}/bills`, { method: "POST", body: JSON.stringify(req) });
}

export function listOpenBills(groupId: string): Promise<BillResponse[]> {
  return apiFetch<BillResponse[]>(`/groups/${groupId}/bills`);
}

export function getBill(groupId: string, billId: string): Promise<BillResponse> {
  return apiFetch<BillResponse>(`/groups/${groupId}/bills/${billId}`);
}

export function setClaim(groupId: string, billId: string, itemId: string, claimed: boolean): Promise<BillResponse> {
  return apiFetch<BillResponse>(`/groups/${groupId}/bills/${billId}/items/${itemId}/claim`, {
    method: "PUT",
    body: JSON.stringify({ claimed }),
  });
}

export function addBillItem(groupId: string, billId: string, item: BillItemInput): Promise<BillResponse> {
  return apiFetch<BillResponse>(`/groups/${groupId}/bills/${billId}/items`, {
    method: "POST",
    body: JSON.stringify(item),
  });
}

export function removeBillItem(groupId: string, billId: string, itemId: string): Promise<BillResponse> {
  return apiFetch<BillResponse>(`/groups/${groupId}/bills/${billId}/items/${itemId}`, { method: "DELETE" });
}

export function finalizeBill(groupId: string, billId: string): Promise<BillResponse> {
  return apiFetch<BillResponse>(`/groups/${groupId}/bills/${billId}/finalize`, { method: "POST" });
}

export function cancelBill(groupId: string, billId: string): Promise<BillResponse> {
  return apiFetch<BillResponse>(`/groups/${groupId}/bills/${billId}/cancel`, { method: "POST" });
}

// Every event is the bill's complete state (the first one arrives on connect), so the caller
// just replaces what it has. Returns stop().
export function subscribeToBill(groupId: string, billId: string, onBill: (bill: BillResponse) => void): () => void {
  return subscribeToSse<BillResponse>(`/groups/${groupId}/bills/${billId}/stream`, "bill", onBill);
}
