import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { RESET_KEY, clearPending, loadPending, normalizeCode, savePending, secondsUntilResend } from "./verification";

describe("normalizeCode", () => {
  it("keeps digits only, at most six", () => {
    expect(normalizeCode("123 456")).toBe("123456");
    expect(normalizeCode("Code: 987-654")).toBe("987654");
    expect(normalizeCode("1234567890")).toBe("123456");
    expect(normalizeCode("abc")).toBe("");
  });
});

describe("secondsUntilResend", () => {
  const pending = { email: "a@b.c", emailSent: true, resendAfterSeconds: 60, sentAt: 1_000_000 };

  it("counts down from the cooldown", () => {
    expect(secondsUntilResend(pending, 1_000_000)).toBe(60);
    expect(secondsUntilResend(pending, 1_000_000 + 59_500)).toBe(1);
  });

  it("is zero once the cooldown has passed", () => {
    expect(secondsUntilResend(pending, 1_000_000 + 60_000)).toBe(0);
    expect(secondsUntilResend(pending, 1_000_000 + 120_000)).toBe(0);
  });
});

describe("pending emails", () => {
  // Tests run in Node, which has no sessionStorage: a minimal in-memory stand-in.
  beforeEach(() => {
    const store = new Map<string, string>();
    vi.stubGlobal("sessionStorage", {
      getItem: (k: string) => store.get(k) ?? null,
      setItem: (k: string, v: string) => void store.set(k, v),
      removeItem: (k: string) => void store.delete(k),
    });
  });
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it("keeps sign-up and password-reset emails apart", () => {
    savePending({ email: "signup@example.com", emailSent: true, resendAfterSeconds: 60 });
    savePending({ email: "reset@example.com", emailSent: true, resendAfterSeconds: 60 }, RESET_KEY);

    expect(loadPending()?.email).toBe("signup@example.com");
    expect(loadPending(RESET_KEY)?.email).toBe("reset@example.com");

    clearPending(RESET_KEY);
    expect(loadPending(RESET_KEY)).toBeNull();
    expect(loadPending()?.email).toBe("signup@example.com");
  });
});
