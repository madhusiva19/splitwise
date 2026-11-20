import { describe, expect, it } from "vitest";
import { clientIpFrom } from "./clientIp";

describe("clientIpFrom", () => {
  it("takes the entry added by the platform's proxy (one hop)", () => {
    expect(clientIpFrom("203.0.113.7", 1)).toBe("203.0.113.7");
  });

  it("ignores entries the client wrote itself, to the left", () => {
    // The client sent "X-Forwarded-For: 1.2.3.4" hoping to be someone else; the platform
    // appended the real address.
    expect(clientIpFrom("1.2.3.4, 203.0.113.7", 1)).toBe("203.0.113.7");
  });

  it("counts from the right for more than one proxy", () => {
    expect(clientIpFrom("1.2.3.4, 203.0.113.7, 10.0.0.2", 2)).toBe("203.0.113.7");
  });

  it("returns null when hops are not configured", () => {
    expect(clientIpFrom("203.0.113.7", 0)).toBeNull();
  });

  it("returns null when there are fewer entries than hops", () => {
    expect(clientIpFrom("203.0.113.7", 2)).toBeNull();
  });

  it("returns null for a missing header or a non-IP entry", () => {
    expect(clientIpFrom(null, 1)).toBeNull();
    expect(clientIpFrom("unknown", 1)).toBeNull();
  });

  it("accepts IPv6", () => {
    expect(clientIpFrom("2001:db8::1", 1)).toBe("2001:db8::1");
  });
});
