import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { getCurrentUser, logout } from "./auth";

const json = (body: unknown, status = 200) =>
  new Response(JSON.stringify(body), { status, headers: { "Content-Type": "application/json" } });

let storage: Map<string, string>;
let location: { href: string; pathname: string };
let fetchMock: ReturnType<typeof vi.fn>;

beforeEach(() => {
  storage = new Map();
  location = { href: "/", pathname: "/" };
  fetchMock = vi.fn();
  vi.stubGlobal("localStorage", {
    getItem: (k: string) => storage.get(k) ?? null,
    setItem: (k: string, v: string) => void storage.set(k, v),
    removeItem: (k: string) => void storage.delete(k),
  });
  vi.stubGlobal("window", { location });
  vi.stubGlobal("document", { cookie: "XSRF-TOKEN=csrf" });
  vi.stubGlobal("fetch", fetchMock);
});

afterEach(() => {
  vi.unstubAllGlobals();
});

describe("getCurrentUser", () => {
  it("returns the logged-in user from /users/me", async () => {
    fetchMock.mockResolvedValue(json({ userId: "u1", name: "Madhu", email: "madhu@example.com" }));

    await expect(getCurrentUser()).resolves.toEqual({ userId: "u1", name: "Madhu", email: "madhu@example.com" });
    expect(fetchMock.mock.calls[0][0]).toBe("/api/users/me");
  });

  it("returns null when not logged in (after a failed refresh)", async () => {
    location.pathname = "/login"; // keep the redirect out of this test
    fetchMock.mockResolvedValue(json({ message: "Authentication required" }, 401));

    await expect(getCurrentUser()).resolves.toBeNull();
  });

  it("throws on server or network errors instead of treating them as logged out", async () => {
    fetchMock.mockResolvedValueOnce(json({ message: "boom" }, 500));
    await expect(getCurrentUser()).rejects.toThrow("Couldn't load your account");

    fetchMock.mockRejectedValueOnce(new TypeError("Failed to fetch"));
    await expect(getCurrentUser()).rejects.toThrow("Failed to fetch");
  });

  it("removes tokens left in localStorage by the pre-cookie version", async () => {
    for (const k of ["accessToken", "refreshToken", "userId", "userName", "userEmail"]) storage.set(k, "old");
    storage.set("theme", "dark");
    fetchMock.mockResolvedValue(json({ userId: "u1", name: "Madhu", email: "m@example.com" }));

    await getCurrentUser();

    expect([...storage.keys()]).toEqual(["theme"]);
  });
});

describe("logout", () => {
  it("posts to /auth/logout with the CSRF header and goes to /login", async () => {
    fetchMock.mockResolvedValue(new Response(null, { status: 204 }));

    await logout();

    const [url, init] = fetchMock.mock.calls[0];
    expect(url).toBe("/api/auth/logout");
    expect(init.method).toBe("POST");
    expect(init.credentials).toBe("include");
    expect(location.href).toBe("/login");
  });

  it("still goes to /login if the request fails", async () => {
    fetchMock.mockRejectedValue(new TypeError("Failed to fetch"));

    await logout();

    expect(location.href).toBe("/login");
  });
});
