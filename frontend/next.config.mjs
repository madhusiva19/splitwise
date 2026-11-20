// Where the Next server forwards /api/* requests. Server-side only (not NEXT_PUBLIC_), so the
// browser only ever talks to this app's own origin and auth cookies stay first-party.
//
// Note: rewrites are resolved when the app is BUILT, so BACKEND_URL must be set at build time
// (the Dockerfile takes it as a build argument). Changing it later needs a rebuild.
const BACKEND_URL = process.env.BACKEND_URL || "http://localhost:8080";

const isDev = process.env.NODE_ENV !== "production";

// Content-Security-Policy. 'unsafe-inline' scripts are needed for Next's inline bootstrap
// scripts and the theme script in layout.tsx (which must run before paint). Everything is
// served from this origin: fonts are self-hosted by next/font, receipts are blob: URLs, and
// the API is same-origin through the proxy below.
const csp = [
  "default-src 'self'",
  `script-src 'self' 'unsafe-inline'${isDev ? " 'unsafe-eval'" : ""}`,
  "style-src 'self' 'unsafe-inline'",
  "img-src 'self' blob: data:",
  "font-src 'self' data:",
  `connect-src 'self'${isDev ? " ws:" : ""}`,
  "frame-ancestors 'none'",
  "base-uri 'self'",
  "form-action 'self'",
  "object-src 'none'",
].join("; ");

const securityHeaders = [
  { key: "Content-Security-Policy", value: csp },
  { key: "X-Frame-Options", value: "DENY" },
  { key: "X-Content-Type-Options", value: "nosniff" },
  { key: "Referrer-Policy", value: "strict-origin-when-cross-origin" },
  { key: "Permissions-Policy", value: "camera=(), microphone=(), geolocation=(), payment=()" },
  // Browsers ignore HSTS over plain http, so this is harmless locally and active once on HTTPS.
  { key: "Strict-Transport-Security", value: "max-age=31536000; includeSubDomains" },
];

/** @type {import('next').NextConfig} */
const nextConfig = {
  // A self-contained server in .next/standalone, so the Docker image needs no node_modules.
  output: "standalone",
  poweredByHeader: false,
  async headers() {
    return [{ source: "/:path*", headers: securityHeaders }];
  },
  async rewrites() {
    return [
      // src/middleware.ts runs first and adds the visitor's IP plus a shared secret, so the
      // backend can rate-limit per visitor even though every request arrives from this server.
      { source: "/api/:path*", destination: `${BACKEND_URL}/api/:path*` },
    ];
  },
};

export default nextConfig;
