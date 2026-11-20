"use client";

import { FormEvent, useState } from "react";
import Button from "@/components/Button";
import ErrorBanner from "@/components/ErrorBanner";
import { ExpenseResponse, ExpenseShareResponse, respondToExpense } from "@/lib/expenses";

interface ExpenseConfirmationProps {
  groupId: string;
  expense: ExpenseResponse;
  share: ExpenseShareResponse;
  onResponded: (expense: ExpenseResponse) => void;
}

// The signed-in participant's own answer about their share: "looks right" or "dispute" (with a
// reason the payer will see). A disputed share is left out of the balances until the payer
// edits or deletes the expense.
export default function ExpenseConfirmation({ groupId, expense, share, onResponded }: ExpenseConfirmationProps) {
  const [disputing, setDisputing] = useState(false);
  const [reason, setReason] = useState("");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  async function send(status: "CONFIRMED" | "DISPUTED", text?: string) {
    setError(null);
    setBusy(true);
    try {
      onResponded(await respondToExpense(groupId, expense.id, { status, reason: text }));
      setDisputing(false);
      setReason("");
    } catch (err) {
      setError(err instanceof Error ? err.message : "Couldn't save your answer");
    } finally {
      setBusy(false);
    }
  }

  function handleDispute(e: FormEvent) {
    e.preventDefault();
    if (reason.trim()) send("DISPUTED", reason.trim());
  }

  return (
    <div className="mt-3 rounded-xl bg-surface-muted px-3.5 py-3">
      <p className="font-sans text-sm text-ink">
        {share.status === "CONFIRMED"
          ? "You confirmed your share."
          : share.status === "DISPUTED"
            ? "You disputed your share."
            : "Does your share look right?"}
      </p>

      {error && <ErrorBanner className="mt-2" message={error} />}

      {disputing ? (
        <form onSubmit={handleDispute} className="mt-2 space-y-2">
          <label className="block">
            <span className="block font-sans text-xs text-ink-muted">What looks wrong? {expense.paidByName} will see this.</span>
            <input
              type="text"
              value={reason}
              onChange={(e) => setReason(e.target.value)}
              maxLength={200}
              autoFocus
              placeholder="e.g. I wasn't at this dinner"
              className="mt-1 w-full rounded-lg border border-transparent bg-surface px-2.5 py-1.5 font-sans text-sm text-ink outline-none focus:border-primary focus:ring-2 focus:ring-primary/20"
            />
          </label>
          <div className="flex gap-2">
            <Button type="submit" variant="danger" loading={busy} loadingLabel="Sending…" disabled={!reason.trim()}>
              Send dispute
            </Button>
            <Button type="button" variant="ghost" disabled={busy} onClick={() => setDisputing(false)}>
              Cancel
            </Button>
          </div>
        </form>
      ) : (
        <div className="mt-2 flex flex-wrap gap-2">
          {share.status !== "CONFIRMED" && (
            <Button variant="secondary" disabled={busy} onClick={() => send("CONFIRMED")}>
              Looks right
            </Button>
          )}
          <Button variant="ghost" disabled={busy} onClick={() => setDisputing(true)}>
            {share.status === "DISPUTED" ? "Change my reason" : "Dispute"}
          </Button>
        </div>
      )}
    </div>
  );
}
