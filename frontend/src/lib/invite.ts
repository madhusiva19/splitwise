import { apiFetch } from "./api";

// Join-by-link. The token in /join/{token} is remembered while a visitor signs up or logs in,
// so afterwards they land on the invitation instead of an empty dashboard. localStorage (not
// sessionStorage) so it survives opening the emailed code in another tab.

const KEY = "pendingInvite";

export interface InviteLink {
  token: string;
  expiresAt: string;
}

export interface InvitePreview {
  groupName: string;
  invitedByName: string;
  memberCount: number;
  alreadyMember: boolean;
}

export interface JoinResult {
  groupId: string;
  groupName: string;
  alreadyMember: boolean;
}

export function savePendingInvite(token: string): void {
  try {
    localStorage.setItem(KEY, token);
  } catch {
    // storage blocked: the visitor can reopen the link after signing up
  }
}

export function loadPendingInvite(): string | null {
  try {
    return localStorage.getItem(KEY);
  } catch {
    return null;
  }
}

export function clearPendingInvite(): void {
  try {
    localStorage.removeItem(KEY);
  } catch {
    // nothing to clear
  }
}

/** Where to go once signed in: the waiting invitation if there is one, otherwise the dashboard. */
export function postAuthPath(): string {
  const token = loadPendingInvite();
  return token ? joinPath(token) : "/";
}

export function joinPath(token: string): string {
  return `/join/${encodeURIComponent(token)}`;
}

export function joinUrl(origin: string, token: string): string {
  return `${origin}${joinPath(token)}`;
}

export function getInviteLink(groupId: string): Promise<InviteLink> {
  return apiFetch<InviteLink>(`/groups/${groupId}/invite-link`, { method: "POST" });
}

export function resetInviteLink(groupId: string): Promise<InviteLink> {
  return apiFetch<InviteLink>(`/groups/${groupId}/invite-link/reset`, { method: "POST" });
}

export function previewInvite(token: string): Promise<InvitePreview> {
  return apiFetch<InvitePreview>(`/invites/${encodeURIComponent(token)}`);
}

export function acceptInvite(token: string): Promise<JoinResult> {
  return apiFetch<JoinResult>(`/invites/${encodeURIComponent(token)}/accept`, { method: "POST" });
}
