import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { apiFetch, authedFetch } from "./api";

const BASE = "/api";

const json = (body: unknown, status = 200) =>
  new Response(JSON.stringify(body), { status, headers: { "Content-Type": "application/json" } });

let location: { href: string; pathname: string };
let doc: { cookie: string };
let fetchMock: ReturnType<typeof vi.fn>;

const headersOf = (init?: RequestInit) => new Headers(init?.headers);

function callsTo(path: string) {
  return fetchMock.mock.calls.filter(([url]) => url === `${BASE}${path}`);
}

beforeEach(() => {
  location = { href: "/", pathname: "/" };
  doc = { cookie: "" };
  fetchMock = vi.fn();
  vi.stubGlobal("window", { location });
  vi.stubGlobal("document", doc);
  vi.stubGlobal("fetch", fetchMock);
});

afterEach(() => {
  vi.unstubAllGlobals();
});

describe("apiFetch", () => {
  it("lets the browser send cookies and parses the JSON body", async () => {
    fetchMock.mockResolvedValue(json([{ id: "g1" }]));

    await expect(apiFetch("/groups")).resolves.toEqual([{ id: "g1" }]);

    const [url, init] = fetchMock.mock.calls[0];
    expect(url).toBe(`${BASE}/groups`);
    expect(init.credentials).toBe("include");
    expect(headersOf(init).get("Content-Type")).toBe("application/json");
    expect(headersOf(init).has("Authorization")).toBe(false);
  });

  it("echoes the XSRF-TOKEN cookie as a header on state-changing requests", async () => {
    doc.cookie = "theme=dark; XSRF-TOKEN=abc%3D123; other=1";
    fetchMock.mockImplementation(async () => new Response(null, { status: 204 }));

    for (const method of ["POST", "PUT", "PATCH", "DELETE", "post"]) {
      await apiFetch("/groups", { method });
    }

    for (const [, init] of fetchMock.mock.calls) {
      expect(headersOf(init).get("X-XSRF-TOKEN")).toBe("abc=123");
    }
  });

  it("does not send a CSRF header on GET", async () => {
    doc.cookie = "XSRF-TOKEN=abc";
    fetchMock.mockResolvedValue(json([]));

    await apiFetch("/groups");

    expect(headersOf(fetchMock.mock.calls[0][1]).has("X-XSRF-TOKEN")).toBe(false);
  });

  it("leaves Content-Type to the browser for FormData uploads", async () => {
    fetchMock.mockResolvedValue(new Response(null, { status: 204 }));

    await apiFetch("/upload", { method: "POST", body: new FormData() });

    expect(headersOf(fetchMock.mock.calls[0][1]).has("Content-Type")).toBe(false);
  });

  it("returns undefined for 204 No Content", async () => {
    fetchMock.mockResolvedValue(new Response(null, { status: 204 }));

    await expect(apiFetch("/groups/g1", { method: "DELETE" })).resolves.toBeUndefined();
  });

  it("throws the server's error message", async () => {
    fetchMock.mockResolvedValue(json({ message: "You're not a member of this group" }, 403));

    await expect(apiFetch("/groups/g1")).rejects.toThrow("You're not a member of this group");
  });

  it("falls back to the status text when the error body isn't JSON", async () => {
    fetchMock.mockResolvedValue(new Response("<html>oops</html>", { status: 502, statusText: "Bad Gateway" }));

    await expect(apiFetch("/groups")).rejects.toThrow("Bad Gateway");
  });
});

describe("authedFetch on 401", () => {
  it("refreshes via the cookie, then retries the original request", async () => {
    let sessionValid = false;
    fetchMock.mockImplementation(async (url: string) => {
      if (url === `${BASE}/auth/refresh`) {
        sessionValid = true;
        return json({ userId: "u1" });
      }
      return sessionValid ? json({ id: "g1" }) : json({ message: "expired" }, 401);
    });

    await expect(apiFetch("/groups/g1")).resolves.toEqual({ id: "g1" });

    const [[, refreshInit]] = callsTo("/auth/refresh");
    expect(refreshInit.method).toBe("POST");
    expect(refreshInit.credentials).toBe("include");
    expect(refreshInit.body).toBeUndefined(); // the refresh token travels only as a cookie
    expect(callsTo("/groups/g1")).toHaveLength(2);
    expect(location.href).toBe("/");
  });

  it("shares a single refresh between concurrent requests", async () => {
    let releaseRefresh!: () => void;
    const refreshGate = new Promise<void>((resolve) => (releaseRefresh = resolve));
    let sessionValid = false;
    fetchMock.mockImplementation(async (url: string) => {
      if (url === `${BASE}/auth/refresh`) {
        await refreshGate;
        sessionValid = true;
        return json({ userId: "u1" });
      }
      return sessionValid ? json({ url }) : json({ message: "expired" }, 401);
    });

    const pending = Promise.all([apiFetch("/groups"), apiFetch("/notifications"), apiFetch("/groups/g1")]);
    await vi.waitFor(() => expect(callsTo("/auth/refresh")).toHaveLength(1));
    await new Promise((r) => setTimeout(r, 0)); // let the other two hit their 401 too
    releaseRefresh();

    await expect(pending).resolves.toHaveLength(3);
    expect(callsTo("/auth/refresh")).toHaveLength(1);
  });

  it("redirects to /login when the refresh fails and the retry is still 401", async () => {
    fetchMock.mockImplementation(async (url: string) =>
      url === `${BASE}/auth/refresh` ? json({ message: "revoked" }, 401) : json({ message: "Session expired" }, 401)
    );

    await expect(apiFetch("/groups")).rejects.toThrow("Session expired");

    expect(location.href).toBe("/login");
    expect(callsTo("/groups")).toHaveLength(2);
  });

  it("stays on the page when redirect is off (pages that are open to visitors)", async () => {
    fetchMock.mockImplementation(async (url: string) =>
      url === `${BASE}/auth/refresh` ? json({ message: "none" }, 401) : json({ message: "Authentication required" }, 401)
    );

    const res = await authedFetch("/users/me", {}, false);

    expect(res.status).toBe(401);
    expect(location.href).toBe("/");
  });

  it("recovers without a redirect when another tab already rotated the cookies", async () => {
    // This tab's refresh loses the race (its refresh cookie was just rotated away), but the other
    // tab's new access cookie is already set, so the retry succeeds.
    let groupCalls = 0;
    fetchMock.mockImplementation(async (url: string) => {
      if (url === `${BASE}/auth/refresh`) return json({ message: "revoked" }, 401);
      return ++groupCalls === 1 ? json({ message: "expired" }, 401) : json({ id: "g1" });
    });

    await expect(apiFetch("/groups/g1")).resolves.toEqual({ id: "g1" });
    expect(location.href).toBe("/");
  });

  it("never refreshes for auth endpoints (401 there means bad credentials)", async () => {
    fetchMock.mockResolvedValue(json({ message: "Invalid email or password" }, 401));

    await expect(apiFetch("/auth/login", { method: "POST", body: "{}" })).rejects.toThrow("Invalid email or password");

    expect(callsTo("/auth/refresh")).toHaveLength(0);
    expect(location.href).toBe("/");
  });

  it("does not redirect when already on the login page", async () => {
    location.pathname = "/login";
    location.href = "/login?next=x";
    fetchMock.mockResolvedValue(json({ message: "nope" }, 401));

    const res = await authedFetch("/users/me");

    expect(res.status).toBe(401);
    expect(location.href).toBe("/login?next=x");
  });

  it("passes non-JSON responses through untouched (receipts, SSE)", async () => {
    fetchMock.mockResolvedValue(new Response(new Blob(["png-bytes"]), { status: 200 }));

    const res = await authedFetch("/groups/g1/expenses/e1/receipt");

    expect(await res.text()).toBe("png-bytes");
    expect(fetchMock.mock.calls[0][1].credentials).toBe("include");
  });
});
