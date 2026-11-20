import { NextResponse, type NextRequest } from "next/server";
import { clientIpFrom } from "@/lib/clientIp";

// Runs on every /api/* request before next.config.mjs proxies it to the backend.
//
// The backend rate-limits logins per client IP, but behind this proxy every request comes from
// the Next server's own address. So this middleware tells the backend who the real visitor is
// (X-Client-IP), and proves the message comes from us with a shared secret (X-Proxy-Secret).
// The backend only believes X-Client-IP when the secret matches PROXY_SHARED_SECRET.
//
// Whatever a visitor sends in those two headers is always dropped first, so they can't spoof it.

const CLIENT_IP_HEADER = "x-client-ip";
const PROXY_SECRET_HEADER = "x-proxy-secret";

// TRUSTED_PROXY_HOPS: how many proxies the host puts in front of this app (see lib/clientIp.ts).
export function middleware(request: NextRequest) {
  const headers = new Headers(request.headers);
  headers.delete(CLIENT_IP_HEADER);
  headers.delete(PROXY_SECRET_HEADER);

  const secret = process.env.PROXY_SHARED_SECRET;
  const hops = Number.parseInt(process.env.TRUSTED_PROXY_HOPS ?? "0", 10);
  const clientIp =
    clientIpFrom(request.headers.get("x-forwarded-for"), Number.isNaN(hops) ? 0 : hops) ??
    // Set by some hosts (e.g. Vercel) directly.
    (request as NextRequest & { ip?: string }).ip ??
    null;

  if (secret && clientIp) {
    headers.set(CLIENT_IP_HEADER, clientIp);
    headers.set(PROXY_SECRET_HEADER, secret);
  }

  return NextResponse.next({ request: { headers } });
}

export const config = {
  matcher: "/api/:path*",
};
