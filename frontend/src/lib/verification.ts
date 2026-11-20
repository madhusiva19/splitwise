import { apiFetch } from "./api";
import type { AuthResponse } from "./auth";

// Sign-up with an emailed one-time code. The email waiting for verification is kept in
// sessionStorage (not the URL), so it doesn't end up in browser history or server logs.

export interface VerificationPendingResponse {
  email: string;
  /** false when the mail server refused; the page then suggests "Resend code". */
  emailSent: boolean;
  resendAfterSeconds: number;
}

export interface PendingVerification extends VerificationPendingResponse {
  /** When the code was last sent (ms since epoch), for the resend countdown. */
  sentAt: number;
}

const KEY = "pendingVerification";
/** The forgot-password flow keeps its own pending email, separate from sign-up's. */
export const RESET_KEY = "pendingPasswordReset";

export function savePending(res: VerificationPendingResponse, key: string = KEY): void {
  const value: PendingVerification = { ...res, sentAt: Date.now() };
  try {
    sessionStorage.setItem(key, JSON.stringify(value));
  } catch {
    // storage blocked: the verify page will ask for the email again
  }
}

export function loadPending(key: string = KEY): PendingVerification | null {
  try {
    const raw = sessionStorage.getItem(key);
    if (!raw) return null;
    const parsed = JSON.parse(raw) as PendingVerification;
    return typeof parsed.email === "string" ? parsed : null;
  } catch {
    return null;
  }
}

export function clearPending(key: string = KEY): void {
  try {
    sessionStorage.removeItem(key);
  } catch {
    // nothing to clear
  }
}

export function signup(name: string, email: string, password: string): Promise<VerificationPendingResponse> {
  return apiFetch<VerificationPendingResponse>("/auth/signup", {
    method: "POST",
    body: JSON.stringify({ name, email, password }),
  });
}

export function resendCode(email: string): Promise<VerificationPendingResponse> {
  return apiFetch<VerificationPendingResponse>("/auth/resend-code", {
    method: "POST",
    body: JSON.stringify({ email }),
  });
}

/** On success the backend sets the session cookies: the user is signed in. */
export function verifyCode(email: string, code: string): Promise<AuthResponse> {
  return apiFetch<AuthResponse>("/auth/verify-email", {
    method: "POST",
    body: JSON.stringify({ email, code }),
  });
}

/** Emails a reset code if the address has an account. The answer is the same either way. */
export function forgotPassword(email: string): Promise<VerificationPendingResponse> {
  return apiFetch<VerificationPendingResponse>("/auth/forgot-password", {
    method: "POST",
    body: JSON.stringify({ email }),
  });
}

/** Sets the new password and signs the account out everywhere; the user then logs in again. */
export function resetPassword(email: string, code: string, newPassword: string): Promise<void> {
  return apiFetch<void>("/auth/reset-password", {
    method: "POST",
    body: JSON.stringify({ email, code, newPassword }),
  });
}

/** Seconds until "Resend code" is allowed again (0 when it already is). */
export function secondsUntilResend(pending: PendingVerification, now: number = Date.now()): number {
  const ready = pending.sentAt + pending.resendAfterSeconds * 1000;
  return Math.max(0, Math.ceil((ready - now) / 1000));
}

/** Keeps digits only, at most 6, so pasted codes like "123 456" or "Code: 123456" work. */
export function normalizeCode(input: string): string {
  return input.replace(/\D/g, "").slice(0, 6);
}
