import { apiFetch, authedFetch } from "./api";
import type { GroupType } from "./groupTypes";

export interface GroupMember {
  userId: string;
  name: string;
  email: string;
  // Relative share for "By weight" (income-fair) splits. 1 for everyone until the creator sets it.
  weight: number;
}

export interface GroupResponse {
  id: string;
  name: string;
  createdByUserId: string;
  createdByName: string;
  createdAt: string;
  currency: string;
  currencySymbol: string;
  groupType: GroupType;
  members: GroupMember[];
}

export interface GroupSummaryResponse {
  id: string;
  name: string;
  memberCount: number;
  createdAt: string;
  currency: string;
  currencySymbol: string;
  groupType: GroupType;
  /** Your net position in this group: positive = you are owed, negative = you owe. */
  yourBalance: number;
  memberNames: string[];
}

export function createGroup(name: string, currency: string, groupType: GroupType): Promise<GroupResponse> {
  return apiFetch<GroupResponse>("/groups", {
    method: "POST",
    body: JSON.stringify({ name, currency, groupType }),
  });
}

export async function listGroups(): Promise<GroupSummaryResponse[]> {
  const groups = await apiFetch<GroupSummaryResponse[]>("/groups");
  // An older backend may not send the balance or the member names yet: show "settled" and no
  // avatars rather than crash the home page.
  return groups.map((g) => ({ ...g, yourBalance: g.yourBalance ?? 0, memberNames: g.memberNames ?? [] }));
}

export function getGroup(groupId: string): Promise<GroupResponse> {
  return apiFetch<GroupResponse>(`/groups/${groupId}`);
}

export function addMember(groupId: string, email: string): Promise<GroupResponse> {
  return apiFetch<GroupResponse>(`/groups/${groupId}/members`, {
    method: "POST",
    body: JSON.stringify({ email }),
  });
}

export function updateWeights(
  groupId: string,
  weights: { userId: string; weight: number }[]
): Promise<GroupResponse> {
  return apiFetch<GroupResponse>(`/groups/${groupId}/weights`, {
    method: "PUT",
    body: JSON.stringify({ weights }),
  });
}

export function deleteGroup(groupId: string): Promise<void> {
  return apiFetch<void>(`/groups/${groupId}`, {
    method: "DELETE",
  });
}

function viewerTimeZone(): string | null {
  try {
    return Intl.DateTimeFormat().resolvedOptions().timeZone || null;
  } catch {
    return null;
  }
}

function fileNameFromDisposition(header: string | null): string | null {
  if (!header) return null;
  const encoded = /filename\*=UTF-8''([^;]+)/i.exec(header);
  if (encoded) return decodeURIComponent(encoded[1]);
  const plain = /filename="?([^";]+)"?/i.exec(header);
  return plain ? plain[1] : null;
}

// Downloads the group summary PDF. Fetched as a blob (not a plain link) so an expired access
// token is refreshed and retried like any other request. Dates in the PDF use the viewer's
// time zone.
export async function downloadGroupSummaryPdf(groupId: string): Promise<void> {
  const tz = viewerTimeZone();
  const query = tz ? `?tz=${encodeURIComponent(tz)}` : "";
  const res = await authedFetch(`/groups/${groupId}/summary.pdf${query}`);
  if (!res.ok) {
    const body = await res.json().catch(() => ({ message: res.statusText }));
    throw new Error(body.message || "Failed to export PDF");
  }

  const blob = await res.blob();
  const url = URL.createObjectURL(blob);
  const link = document.createElement("a");
  link.href = url;
  link.download = fileNameFromDisposition(res.headers.get("Content-Disposition")) ?? "group-summary.pdf";
  document.body.appendChild(link);
  link.click();
  document.body.removeChild(link);
  // Give the browser a moment to start the download before the URL is released.
  setTimeout(() => URL.revokeObjectURL(url), 1000);
}

export function leaveGroup(groupId: string): Promise<void> {
  return apiFetch<void>(`/groups/${groupId}/members/me`, {
    method: "DELETE",
  });
}
