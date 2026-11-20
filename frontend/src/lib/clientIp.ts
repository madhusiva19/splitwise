/**
 * The visitor's IP as seen by the hosting platform's load balancer. `trustedHops` is how many
 * proxies the platform puts in front of this app (Render, Railway and Fly: 1). Each proxy
 * appends the address it received the request from, so the client is that many entries from
 * the right; anything further left was written by the client and can't be trusted.
 */
export function clientIpFrom(forwardedFor: string | null, trustedHops: number): string | null {
  if (!forwardedFor || trustedHops < 1) return null;
  const hops = forwardedFor
    .split(",")
    .map((h) => h.trim())
    .filter(Boolean);
  if (hops.length < trustedHops) return null;
  const candidate = hops[hops.length - trustedHops];
  return isIp(candidate) ? candidate : null;
}

function isIp(value: string): boolean {
  return /^\d{1,3}(\.\d{1,3}){3}$/.test(value) || (value.includes(":") && /^[0-9a-fA-F:.]+$/.test(value));
}
