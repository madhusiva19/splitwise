import { apiFetch } from "./api";
import { subscribeToSse } from "./sse";

export type NotificationType =
  | "GROUP_INVITE"
  | "SHOPPING_ASSIGNED"
  | "CHORE_ASSIGNED"
  | "ADDED_TO_GROUP"
  | "EXPENSE_ADDED"
  | "SETTLEMENT_RECORDED"
  | "RECURRING_EXPENSE_CREATED"
  | "RECURRING_EXPENSE_PAUSED"
  | "MEMBER_LEFT"
  | "PAYMENT_REMINDER"
  | "SETTLE_UP_NUDGE"
  | "BILL_STARTED"
  | "EXPENSE_DISPUTED";

export interface NotificationResponse {
  id: string;
  type: NotificationType;
  message: string;
  groupId: string | null;
  // Only on GROUP_INVITE: the invite link's token, which opens /join/{token}.
  inviteToken?: string | null;
  read: boolean;
  createdAt: string;
}

export interface UnreadCountResponse {
  count: number;
}

export function listNotifications(): Promise<NotificationResponse[]> {
  return apiFetch<NotificationResponse[]>("/notifications");
}

export function getUnreadCount(): Promise<UnreadCountResponse> {
  return apiFetch<UnreadCountResponse>("/notifications/unread-count");
}

export function markAsRead(id: string): Promise<void> {
  return apiFetch<void>(`/notifications/${id}/read`, { method: "PATCH" });
}

export function markAllAsRead(): Promise<void> {
  return apiFetch<void>("/notifications/read-all", { method: "PATCH" });
}

// Live notifications over SSE; see subscribeToSse for the reconnect behaviour.
export function subscribeToNotifications(onNotification: (n: NotificationResponse) => void): () => void {
  return subscribeToSse<NotificationResponse>("/notifications/stream", "notification", onNotification);
}
