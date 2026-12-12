"use client";

import { useEffect, useState } from "react";
import { ExpenseHistoryEntry, getExpenseHistory } from "@/lib/expenses";
import { formatWhen } from "@/lib/format";

interface ExpenseHistoryProps {
  groupId: string;
  expenseId: string;
  // Changes when the expense is edited or restored, so an open list refreshes itself.
  version: string;
}

const ACTION_LABEL: Record<ExpenseHistoryEntry["action"], string> = {
  CREATED: "Created",
  EDITED: "Edited",
  DELETED: "Deleted",
  RESTORED: "Restored",
};

// Who did what to an expense and when, oldest first.
export default function ExpenseHistory({ groupId, expenseId, version }: ExpenseHistoryProps) {
  const [entries, setEntries] = useState<ExpenseHistoryEntry[] | null>(null);
  const [error, setError] = useState(false);

  useEffect(() => {
    setError(false);
    getExpenseHistory(groupId, expenseId)
      .then(setEntries)
      .catch(() => setError(true));
  }, [groupId, expenseId, version]);

  if (error) return <p className="mt-2 font-sans text-xs text-negative">Couldn’t load the history.</p>;
  if (entries === null) return <p className="mt-2 font-sans text-xs text-ink-muted">Loading history…</p>;
  if (entries.length === 0) {
    return <p className="mt-2 font-sans text-xs text-ink-muted">No history was recorded for this expense.</p>;
  }

  return (
    <ol className="mt-2 space-y-2 border-l border-border pl-3" aria-label="Expense history">
      {entries.map((entry) => (
        <li key={entry.id} className="font-sans text-xs">
          <p className="text-ink">
            <span className="font-semibold">{ACTION_LABEL[entry.action]}</span> by {entry.actorName}
            <span className="text-ink-muted"> · {formatWhen(entry.createdAt)}</span>
          </p>
          <p className="mt-0.5 text-ink-muted">{entry.summary}</p>
        </li>
      ))}
    </ol>
  );
}
