import { apiFetch, authedFetch } from "./api";

export type NotificationType =
  | "ADDED_TO_GROUP"
  | "EXPENSE_ADDED"
  | "SETTLEMENT_RECORDED"
  | "RECURRING_EXPENSE_CREATED"
  | "RECURRING_EXPENSE_PAUSED"
  | "MEMBER_LEFT"
  | "PAYMENT_REMINDER"
  | "SETTLE_UP_NUDGE";

export interface NotificationResponse {
  id: string;
  type: NotificationType;
  message: string;
  groupId: string | null;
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

// Streams the response body via authedFetch (rather than native EventSource) and parses the
// text/event-stream format by hand, so an expired access token is refreshed and the stream
// reconnects instead of failing with 401 on every retry. Reconnects with a fixed
// delay whenever the stream ends or errors (server restart, brief network drop, the 30-minute
// server-side timeout) — the caller just gets a stop() function to tear it down on unmount.
export function subscribeToNotifications(onNotification: (n: NotificationResponse) => void): () => void {
  const RECONNECT_DELAY_MS = 3000;
  let stopped = false;
  let abortController: AbortController | null = null;

  async function connectOnce() {
    abortController = new AbortController();
    const res = await authedFetch("/notifications/stream", { signal: abortController.signal });
    if (res.status === 401) {
      // Refresh already failed and authedFetch is sending the user to /login — stop retrying.
      stopped = true;
      return;
    }
    if (!res.ok || !res.body) throw new Error(`Notification stream failed: ${res.status}`);

    const reader = res.body.getReader();
    const decoder = new TextDecoder();
    let buffer = "";

    while (!stopped) {
      const { done, value } = await reader.read();
      if (done) return;
      buffer += decoder.decode(value, { stream: true });

      let separatorIndex: number;
      while ((separatorIndex = buffer.indexOf("\n\n")) !== -1) {
        const rawEvent = buffer.slice(0, separatorIndex);
        buffer = buffer.slice(separatorIndex + 2);
        handleRawEvent(rawEvent, onNotification);
      }
    }
  }

  async function loop() {
    while (!stopped) {
      try {
        await connectOnce();
      } catch {
        // network error, server restart, or abort — fall through to reconnect below
      }
      if (stopped) return;
      await new Promise((resolve) => setTimeout(resolve, RECONNECT_DELAY_MS));
    }
  }

  loop();

  return () => {
    stopped = true;
    abortController?.abort();
  };
}

function handleRawEvent(rawEvent: string, onNotification: (n: NotificationResponse) => void) {
  let eventName = "message";
  const dataLines: string[] = [];

  for (const line of rawEvent.split("\n")) {
    if (line.startsWith("event:")) eventName = line.slice(6).trim();
    else if (line.startsWith("data:")) dataLines.push(line.slice(5).trim());
    // lines starting with ":" are comments (connection/heartbeat pings) — nothing to parse
  }

  if (eventName !== "notification" || dataLines.length === 0) return;
  try {
    onNotification(JSON.parse(dataLines.join("\n")));
  } catch {
    // malformed event — skip it, the connection itself is still fine
  }
}
