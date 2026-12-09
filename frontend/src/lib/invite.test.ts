import { describe, it, expect, beforeEach } from "vitest";
import { joinPath, joinUrl, postAuthPath, savePendingInvite, clearPendingInvite, loadPendingInvite } from "./invite";

// Vitest runs in node here, so give the module a tiny localStorage.
const store = new Map<string, string>();
beforeEach(() => {
  store.clear();
  (globalThis as { localStorage?: unknown }).localStorage = {
    getItem: (k: string) => store.get(k) ?? null,
    setItem: (k: string, v: string) => void store.set(k, v),
    removeItem: (k: string) => void store.delete(k),
  };
});

describe("invite helpers", () => {
  it("builds the join path and full URL", () => {
    expect(joinPath("abc_-9")).toBe("/join/abc_-9");
    expect(joinUrl("https://app.example", "abc")).toBe("https://app.example/join/abc");
  });

  it("sends a fresh login to the dashboard", () => {
    expect(postAuthPath()).toBe("/");
  });

  it("sends a visitor with a remembered invite to that invitation", () => {
    savePendingInvite("tok123");
    expect(loadPendingInvite()).toBe("tok123");
    expect(postAuthPath()).toBe("/join/tok123");
    clearPendingInvite();
    expect(postAuthPath()).toBe("/");
  });
});
