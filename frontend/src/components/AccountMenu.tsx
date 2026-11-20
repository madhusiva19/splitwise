"use client";

import { useEffect, useRef, useState } from "react";
import Link from "next/link";
import ConfirmDialog from "@/components/ConfirmDialog";
import ErrorBanner from "@/components/ErrorBanner";
import { logout, logoutEverywhere } from "@/lib/auth";

// The person icon in the nav bar: account settings (change password), "Log out" for this browser, and "Log out of all devices"
// for when a phone is lost or a shared computer was left signed in.
export default function AccountMenu() {
  const [open, setOpen] = useState(false);
  const [confirmAll, setConfirmAll] = useState(false);
  const [workingAll, setWorkingAll] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const ref = useRef<HTMLDivElement>(null);
  const buttonRef = useRef<HTMLButtonElement>(null);

  useEffect(() => {
    if (!open) return;
    function onClick(e: MouseEvent) {
      if (ref.current && !ref.current.contains(e.target as Node)) setOpen(false);
    }
    function onKey(e: KeyboardEvent) {
      if (e.key === "Escape") {
        setOpen(false);
        buttonRef.current?.focus();
      }
    }
    document.addEventListener("mousedown", onClick);
    document.addEventListener("keydown", onKey);
    return () => {
      document.removeEventListener("mousedown", onClick);
      document.removeEventListener("keydown", onKey);
    };
  }, [open]);

  async function handleLogoutEverywhere() {
    setError(null);
    setWorkingAll(true);
    try {
      await logoutEverywhere(); // navigates to /login on success
    } catch (err) {
      setWorkingAll(false);
      setConfirmAll(false);
      setError(err instanceof Error ? err.message : "Couldn't log out of all devices");
    }
  }

  const itemClass =
    "block w-full px-4 py-2.5 text-left font-sans text-sm text-ink transition-colors hover:bg-surface-muted focus-visible:bg-surface-muted focus-visible:outline-none";

  return (
    <div className="relative" ref={ref}>
      <button
        ref={buttonRef}
        type="button"
        onClick={() => setOpen((o) => !o)}
        aria-label="Account"
        aria-haspopup="menu"
        aria-expanded={open}
        className="flex h-9 w-9 items-center justify-center rounded-full text-ink transition-colors hover:bg-surface-muted focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-primary"
      >
        <svg
          viewBox="0 0 24 24"
          fill="none"
          stroke="currentColor"
          strokeWidth={1.75}
          strokeLinecap="round"
          strokeLinejoin="round"
          className="h-5 w-5"
          aria-hidden="true"
        >
          <circle cx="12" cy="8" r="4" />
          <path d="M4 21c0-4 3.6-7 8-7s8 3 8 7" />
        </svg>
      </button>

      {open && (
        <div
          role="menu"
          className="absolute right-0 z-50 mt-2 w-60 overflow-hidden rounded-2xl border border-border bg-surface py-1 shadow-card dark:shadow-card-dark"
        >
          <Link href="/account" role="menuitem" className={itemClass} onClick={() => setOpen(false)}>
            Account &amp; password
          </Link>
          <button type="button" role="menuitem" className={itemClass} onClick={() => logout()}>
            Log out
          </button>
          <button
            type="button"
            role="menuitem"
            className={`${itemClass} text-negative`}
            onClick={() => {
              setOpen(false);
              setConfirmAll(true);
            }}
          >
            Log out of all devices
          </button>
        </div>
      )}

      {error && (
        <div className="absolute right-0 z-50 mt-2 w-72">
          <ErrorBanner message={error} />
        </div>
      )}

      <ConfirmDialog
        open={confirmAll}
        title="Log out of all devices?"
        description="You'll be signed out everywhere, including this browser, straight away. Use this if you lost a device or stayed signed in on someone else's computer."
        confirmLabel="Log out everywhere"
        confirmingLabel="Logging out…"
        confirming={workingAll}
        onConfirm={handleLogoutEverywhere}
        onCancel={() => setConfirmAll(false)}
      />
    </div>
  );
}
