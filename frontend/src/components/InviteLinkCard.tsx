"use client";

import { useEffect, useState } from "react";
import QRCode from "qrcode";
import { Capacitor } from "@capacitor/core";
import { Share } from "@capacitor/share";
import Button from "@/components/Button";
import ErrorBanner from "@/components/ErrorBanner";
import { getInviteLink, joinUrl, resetInviteLink } from "@/lib/invite";

interface InviteLinkCardProps {
  groupId: string;
  groupName: string;
  onClose: () => void;
}

// Share a link or QR code. People without an account sign up from it and are brought straight
// back to accept the invitation.
export default function InviteLinkCard({ groupId, groupName, onClose }: InviteLinkCardProps) {
  const [url, setUrl] = useState<string | null>(null);
  const [expiresAt, setExpiresAt] = useState<string | null>(null);
  const [qr, setQr] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [copied, setCopied] = useState(false);
  const [busy, setBusy] = useState(false);

  async function load(reset: boolean) {
    setError(null);
    setBusy(true);
    try {
      const link = await (reset ? resetInviteLink(groupId) : getInviteLink(groupId));
      const full = joinUrl(window.location.origin, link.token);
      setUrl(full);
      setExpiresAt(link.expiresAt);
      setQr(await QRCode.toDataURL(full, { margin: 1, width: 240 }));
      setCopied(false);
    } catch (err) {
      setError(err instanceof Error ? err.message : "Couldn't create the invite link");
    } finally {
      setBusy(false);
    }
  }

  useEffect(() => {
    load(false);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [groupId]);

  async function copy() {
    if (!url) return;
    try {
      await navigator.clipboard.writeText(url);
      setCopied(true);
    } catch {
      setError("Couldn't copy automatically — select the link and copy it.");
    }
  }

  async function share() {
    if (!url) return;
    const message = { title: `Join ${groupName}`, text: `Join "${groupName}" to split expenses:`, url };
    try {
      // The Android app's WebView has no navigator.share, so it uses the native share sheet.
      if (Capacitor.isNativePlatform()) await Share.share(message);
      else await navigator.share(message);
    } catch {
      // closed the share sheet
    }
  }

  const canShare =
    typeof navigator !== "undefined" && (Capacitor.isNativePlatform() || typeof navigator.share === "function");

  return (
    <div className="space-y-4">
      <div className="flex items-start justify-between gap-3">
        <div>
          <h2 className="font-sans text-lg font-bold text-ink">Invite with a link or QR code</h2>
          <p className="mt-1 font-sans text-sm text-ink-muted">
            Anyone with this can join {groupName}. If they have no account yet, they sign up first and
            are brought straight back to accept.
          </p>
        </div>
        <button
          type="button"
          onClick={onClose}
          className="touch-target rounded-full font-sans text-sm font-semibold text-ink-muted hover:text-ink focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-primary"
        >
          Close
        </button>
      </div>

      {error && <ErrorBanner message={error} />}

      {url && (
        <>
          {qr && (
            // eslint-disable-next-line @next/next/no-img-element
            <img src={qr} alt={`QR code to join ${groupName}`} width={240} height={240} className="mx-auto rounded-xl bg-white p-2" />
          )}
          <input
            readOnly
            value={url}
            onFocus={(e) => e.currentTarget.select()}
            aria-label="Invite link"
            className="w-full rounded-xl border border-transparent bg-surface-muted px-3 py-2.5 font-mono text-xs text-ink outline-none focus:border-primary"
          />
          <div className="flex flex-wrap gap-2">
            <Button onClick={copy}>{copied ? "Copied" : "Copy link"}</Button>
            {canShare && (
              <Button onClick={share}>Share…</Button>
            )}
          </div>
          <p className="font-sans text-xs text-ink-muted">
            {expiresAt && `Expires ${new Date(expiresAt).toLocaleDateString()}. `}
            Posted it somewhere by mistake?{" "}
            <button
              type="button"
              disabled={busy}
              onClick={() => load(true)}
              className="font-semibold text-primary hover:opacity-80 disabled:opacity-60"
            >
              Make a new link
            </button>{" "}
            (the old one stops working).
          </p>
        </>
      )}
      {!url && !error && <p role="status" className="font-sans text-sm text-ink-muted">Creating link…</p>}
    </div>
  );
}
