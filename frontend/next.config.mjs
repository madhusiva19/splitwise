// Where the Next server forwards /api/* requests. Server-side only (not NEXT_PUBLIC_), so the
// browser only ever talks to this app's own origin and auth cookies stay first-party.
const BACKEND_URL = process.env.BACKEND_URL || "http://localhost:8080";

/** @type {import('next').NextConfig} */
const nextConfig = {
  async rewrites() {
    return [
      // Note: this proxy does not add the real client IP to X-Forwarded-For (and passes a
      // client-supplied one through untouched), so never list the Next server in the backend's
      // AUTH_RATE_LIMIT_TRUSTED_PROXIES. In production, route /api at a real reverse proxy instead.
      { source: "/api/:path*", destination: `${BACKEND_URL}/api/:path*` },
    ];
  },
};

export default nextConfig;
