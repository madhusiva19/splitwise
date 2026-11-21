"use client";

import { useEffect, useRef, useState } from "react";
import Button from "@/components/Button";

interface ConfirmDialogProps {
  open: boolean;
  title: string;
  description: string;
  // Omit for a plain confirm/cancel dialog. Set to require typing the exact phrase (e.g. the
  // group's name) before the confirm button enables — for irreversible, high-stakes actions.
  confirmationPhrase?: string;
  confirmLabel: string;
  confirmingLabel?: string;
  confirming?: boolean;
  destructive?: boolean;
  onConfirm: () => void;
  onCancel: () => void;
}

const FOCUSABLE = 'button:not([disabled]), input:not([disabled]), a[href], [tabindex]:not([tabindex="-1"])';

// A confirmation dialog for actions that deserve more friction than a single click.
// Plain window.confirm() is too easy to click through without reading; this optionally
// requires typing an exact phrase first for the most catastrophic actions.
//
// Keyboard behaviour: focus moves into the dialog when it opens (to the phrase field, or to
// Cancel, so Enter can't confirm a destructive action by accident), Tab stays inside it, Escape
// closes it, and focus goes back to whatever opened it. The page behind it doesn't scroll.
export default function ConfirmDialog({
  open,
  title,
  description,
  confirmationPhrase,
  confirmLabel,
  confirmingLabel,
  confirming,
  destructive = true,
  onConfirm,
  onCancel,
}: ConfirmDialogProps) {
  const [input, setInput] = useState("");
  const dialogRef = useRef<HTMLDivElement>(null);
  const cancelRef = useRef<HTMLButtonElement>(null);

  useEffect(() => {
    if (open) setInput("");
  }, [open]);

  useEffect(() => {
    if (!open) return;

    const opener = document.activeElement instanceof HTMLElement ? document.activeElement : null;
    const previousOverflow = document.body.style.overflow;
    document.body.style.overflow = "hidden";
    if (confirmationPhrase === undefined) cancelRef.current?.focus();

    function handleKeyDown(e: KeyboardEvent) {
      if (e.key === "Escape") {
        onCancel();
        return;
      }
      if (e.key !== "Tab" || !dialogRef.current) return;
      const focusable = Array.from(dialogRef.current.querySelectorAll<HTMLElement>(FOCUSABLE));
      if (focusable.length === 0) return;
      const first = focusable[0];
      const last = focusable[focusable.length - 1];
      if (e.shiftKey && document.activeElement === first) {
        e.preventDefault();
        last.focus();
      } else if (!e.shiftKey && document.activeElement === last) {
        e.preventDefault();
        first.focus();
      }
    }
    document.addEventListener("keydown", handleKeyDown);
    return () => {
      document.removeEventListener("keydown", handleKeyDown);
      document.body.style.overflow = previousOverflow;
      opener?.focus();
    };
  }, [open, onCancel, confirmationPhrase]);

  if (!open) return null;

  const matches = confirmationPhrase === undefined || input.trim() === confirmationPhrase;

  return (
    <div
      className="fixed inset-0 z-50 flex items-center justify-center bg-ink/50 px-4"
      onMouseDown={(e) => {
        if (e.target === e.currentTarget) onCancel();
      }}
    >
      <div
        ref={dialogRef}
        role="dialog"
        aria-modal="true"
        aria-labelledby="confirm-dialog-title"
        aria-describedby="confirm-dialog-description"
        className="max-h-[calc(100vh-2rem)] w-full max-w-sm overflow-y-auto rounded-2xl border border-border bg-surface p-6 shadow-card dark:shadow-card-dark"
      >
        <h2 id="confirm-dialog-title" className="font-sans text-base font-bold text-ink">
          {title}
        </h2>
        <p id="confirm-dialog-description" className="mt-2 font-sans text-sm text-ink-muted">
          {description}
        </p>

        {confirmationPhrase !== undefined && (
          <label className="mt-4 block">
            <span className="block font-sans text-xs text-ink-muted">
              Type <span className="font-semibold text-ink">{confirmationPhrase}</span> to confirm
            </span>
            <input
              type="text"
              value={input}
              onChange={(e) => setInput(e.target.value)}
              autoFocus
              autoComplete="off"
              className={`mt-1.5 w-full rounded-xl border bg-surface-muted px-4 py-2.5 font-sans text-ink outline-none transition-colors focus:ring-2 focus:ring-offset-0 ${
                destructive
                  ? "border-transparent focus:border-negative focus:ring-negative/20"
                  : "border-transparent focus:border-primary focus:ring-primary/20"
              }`}
            />
          </label>
        )}

        <div className="mt-5 flex gap-3">
          <Button
            variant={destructive ? "danger" : "primary"}
            fullWidth
            onClick={onConfirm}
            disabled={!matches}
            loading={confirming}
            loadingLabel={confirmingLabel}
          >
            {confirmLabel}
          </Button>
          <button
            ref={cancelRef}
            type="button"
            onClick={onCancel}
            className="inline-flex min-h-11 items-center justify-center rounded-full border border-border px-5 py-2.5 font-sans text-sm font-semibold text-ink transition-colors hover:bg-surface-muted focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-primary sm:min-h-0"
          >
            Cancel
          </button>
        </div>
      </div>
    </div>
  );
}
