import { apiFetch, authedFetch } from "./api";

// Who the session belongs to. Tokens themselves are httpOnly cookies the page can't read.
export interface AuthResponse {
  userId: string;
  name: string;
  email: string;
}

// Earlier versions kept the tokens (and a copy of the user) in localStorage. Nothing reads
// them any more; remove them so stale tokens don't sit around for an XSS payload to find.
const LEGACY_STORAGE_KEYS = ["accessToken", "refreshToken", "userId", "userName", "userEmail"];

export function clearLegacyAuthStorage(): void {
  try {
    LEGACY_STORAGE_KEYS.forEach((key) => localStorage.removeItem(key));
  } catch {
    // storage unavailable (private mode, blocked site data) — nothing to clean up
  }
}

// null means "not logged in" (authedFetch has already tried a refresh). Network or server
// errors throw instead, so a flaky connection shows an error rather than a surprise logout.
export async function getCurrentUser(): Promise<AuthResponse | null> {
  clearLegacyAuthStorage();
  const res = await authedFetch("/users/me");
  if (res.status === 401) return null;
  if (!res.ok) throw new Error("Couldn't load your account — please try again");
  return res.json();
}

// Revokes the refresh token server-side and clears the auth cookies (best-effort — the user is
// sent to /login either way).
export async function logout(): Promise<void> {
  try {
    await apiFetch<void>("/auth/logout", { method: "POST" });
  } catch {
    // network error — still leave the app below
  }
  clearLegacyAuthStorage();
  window.location.href = "/login";
}
