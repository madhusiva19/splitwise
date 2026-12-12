// Same-origin by default: next.config.mjs proxies /api/* to the backend (BACKEND_URL).
export const API_BASE_URL = process.env.NEXT_PUBLIC_API_BASE_URL || "/api";

// Auth lives in httpOnly cookies set by the backend — this code never sees a token. All it has
// to do is let the browser send cookies, echo the CSRF cookie back as a header on
// state-changing requests, and recover from an expired access token.

const CSRF_COOKIE = "XSRF-TOKEN";
const CSRF_HEADER = "X-XSRF-TOKEN";
const UNSAFE_METHODS = new Set(["POST", "PUT", "PATCH", "DELETE"]);

function readCookie(name: string): string | null {
  if (typeof document === "undefined") return null;
  const entry = document.cookie.split("; ").find((c) => c.startsWith(`${name}=`));
  return entry ? decodeURIComponent(entry.slice(name.length + 1)) : null;
}

function withCredentials(init: RequestInit): RequestInit {
  const headers = new Headers(init.headers);
  const method = (init.method ?? "GET").toUpperCase();
  if (UNSAFE_METHODS.has(method)) {
    const csrf = readCookie(CSRF_COOKIE);
    if (csrf) headers.set(CSRF_HEADER, csrf);
  }
  return { ...init, headers, credentials: "include" };
}

// One refresh at a time: concurrent 401s (several requests fired on page load, the SSE
// stream, ...) all wait on the same call instead of each rotating the refresh token.
let refreshPromise: Promise<boolean> | null = null;

function refreshSession(): Promise<boolean> {
  if (!refreshPromise) {
    refreshPromise = fetch(`${API_BASE_URL}/auth/refresh`, { method: "POST", credentials: "include" })
      .then((res) => res.ok)
      .catch(() => false)
      .finally(() => {
        refreshPromise = null;
      });
  }
  return refreshPromise;
}

function redirectToLogin(): void {
  if (typeof window !== "undefined" && window.location.pathname !== "/login") {
    window.location.href = "/login";
  }
}

// fetch() against the API with cookie auth, CSRF, and one refresh-and-retry on 401. Returns
// the raw Response so non-JSON callers (receipt images, the SSE stream, multipart uploads)
// can use it too. Auth endpoints themselves are never retried — a 401 from /auth/login just
// means wrong credentials.
// Pages that are fine for visitors who aren't logged in (the invite page) pass redirect=false,
// so a 401 comes back as a normal response instead of bouncing them to /login.
export async function authedFetch(path: string, init: RequestInit = {}, redirect = true): Promise<Response> {
  const send = () => fetch(`${API_BASE_URL}${path}`, withCredentials(init));

  let res = await send();
  if (res.status !== 401 || path.startsWith("/auth/")) return res;

  // Retry even if this refresh failed: another tab may have just rotated the shared cookies,
  // in which case its new access token is already in place and the retry succeeds.
  await refreshSession();
  res = await send();

  if (res.status === 401 && redirect) redirectToLogin();
  return res;
}

/** An error response from the API: the message to show, plus the HTTP status and, for some
 * errors, a machine-readable code (e.g. "EMAIL_NOT_VERIFIED"). */
export class ApiError extends Error {
  readonly status: number;
  readonly code?: string;

  constructor(message: string, status: number, code?: string) {
    super(message);
    this.name = "ApiError";
    this.status = status;
    this.code = code;
  }
}

export async function apiFetch<T>(path: string, options: RequestInit = {}): Promise<T> {
  const headers = new Headers(options.headers);
  // FormData must set its own multipart Content-Type (with the boundary).
  if (!(options.body instanceof FormData) && !headers.has("Content-Type")) {
    headers.set("Content-Type", "application/json");
  }

  const res = await authedFetch(path, { ...options, headers });

  if (!res.ok) {
    const body = await res.json().catch(() => ({ message: res.statusText }));
    throw new ApiError(body.message || "Request failed", res.status, body.code);
  }

  // 204 No Content (e.g. logout) has no body to parse
  if (res.status === 204) return undefined as T;

  return res.json() as Promise<T>;
}
