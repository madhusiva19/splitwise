import { apiFetch } from "./api";

export type ChoreRepeat = "NONE" | "DAILY" | "WEEKLY";

export interface Chore {
  id: string;
  title: string;
  assignedToUserId: string | null;
  assignedToName: string | null;
  dueDate: string | null; // yyyy-mm-dd
  repeat: ChoreRepeat;
  rotate: boolean;
  done: boolean;
  lastCompletedByName: string | null;
  lastCompletedAt: string | null;
  createdAt: string;
}

export const REPEAT_OPTIONS: { value: ChoreRepeat; label: string }[] = [
  { value: "NONE", label: "Once" },
  { value: "DAILY", label: "Every day" },
  { value: "WEEKLY", label: "Every week" },
];

const base = (groupId: string) => `/groups/${groupId}/chores`;

export function listChores(groupId: string): Promise<Chore[]> {
  return apiFetch<Chore[]>(base(groupId));
}

export function createChore(
  groupId: string,
  input: { title: string; assignedToUserId: string | null; dueDate: string | null; repeat: ChoreRepeat; rotate: boolean }
): Promise<Chore> {
  return apiFetch<Chore>(base(groupId), { method: "POST", body: JSON.stringify(input) });
}

export function assignChore(groupId: string, choreId: string, assignedToUserId: string | null): Promise<Chore> {
  return apiFetch<Chore>(`${base(groupId)}/${choreId}/assignee`, {
    method: "PUT",
    body: JSON.stringify({ assignedToUserId }),
  });
}

export function markChoreDone(groupId: string, choreId: string): Promise<Chore> {
  return apiFetch<Chore>(`${base(groupId)}/${choreId}/done`, { method: "POST" });
}

export function reopenChore(groupId: string, choreId: string): Promise<Chore> {
  return apiFetch<Chore>(`${base(groupId)}/${choreId}/reopen`, { method: "POST" });
}

export function deleteChore(groupId: string, choreId: string): Promise<void> {
  return apiFetch<void>(`${base(groupId)}/${choreId}`, { method: "DELETE" });
}

// ---- dates (plain yyyy-mm-dd strings, in the viewer's own calendar) ----

/** Today as yyyy-mm-dd in the viewer's time zone. */
export function todayLocal(now: Date = new Date()): string {
  const m = String(now.getMonth() + 1).padStart(2, "0");
  const d = String(now.getDate()).padStart(2, "0");
  return `${now.getFullYear()}-${m}-${d}`;
}

function dayNumber(iso: string): number {
  const [y, m, d] = iso.split("-").map(Number);
  return Math.round(Date.UTC(y, m - 1, d) / 86_400_000);
}

/** Whole days from today to the due date: negative when it is overdue. */
export function daysUntil(due: string, today: string): number {
  return dayNumber(due) - dayNumber(today);
}

export function dueLabel(due: string | null, today: string): string {
  if (!due) return "No date";
  const n = daysUntil(due, today);
  if (n < -1) return `Overdue by ${-n} days`;
  if (n === -1) return "Overdue by 1 day";
  if (n === 0) return "Due today";
  if (n === 1) return "Due tomorrow";
  const [y, m, d] = due.split("-").map(Number);
  return `Due ${new Date(y, m - 1, d).toLocaleDateString(undefined, { weekday: "short", day: "numeric", month: "short" })}`;
}

export function isOverdue(due: string | null, today: string): boolean {
  return due !== null && daysUntil(due, today) < 0;
}

/** Open chores, most urgent first: overdue, then by date, undated last. */
export function sortOpenChores(chores: Chore[]): Chore[] {
  return [...chores].sort((a, b) => {
    if (a.dueDate === b.dueDate) return a.title.localeCompare(b.title);
    if (a.dueDate === null) return 1;
    if (b.dueDate === null) return -1;
    return a.dueDate < b.dueDate ? -1 : 1;
  });
}
