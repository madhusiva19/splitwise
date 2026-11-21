"use client";

import { useState } from "react";
import Card from "@/components/Card";
import Money from "@/components/Money";
import EmptyState from "@/components/EmptyState";
import ErrorBanner from "@/components/ErrorBanner";
import { formatCategory } from "@/lib/expenses";
import {
  deactivateRecurringExpense,
  formatFrequency,
  formatNextRunAt,
  RecurringExpenseResponse,
} from "@/lib/recurringExpenses";

interface RecurringExpensesListProps {
  groupId: string;
  templates: RecurringExpenseResponse[];
  currentUserId: string;
  onDeactivated: (templateId: string) => void;
}

function RecurringExpenseItem({
  groupId,
  template,
  canDeactivate,
  onDeactivated,
}: {
  groupId: string;
  template: RecurringExpenseResponse;
  canDeactivate: boolean;
  onDeactivated: (templateId: string) => void;
}) {
  const [deactivating, setDeactivating] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const paused = !template.active && template.deactivatedReason !== null;

  async function handleDeactivate() {
    if (!window.confirm("Stop this recurring expense?")) return;
    setError(null);
    setDeactivating(true);
    try {
      await deactivateRecurringExpense(groupId, template.id);
      onDeactivated(template.id);
    } catch (err) {
      setError(err instanceof Error ? err.message : "Failed to cancel");
      setDeactivating(false);
    }
  }

  return (
    <Card>
      <div className="flex items-start justify-between gap-3">
        <div>
          <div className="flex items-center gap-2">
            <p className="font-sans text-base font-semibold text-ink">{template.description}</p>
            <span className="rounded-full bg-surface-muted px-2.5 py-0.5 font-sans text-xs text-ink-muted">
              {formatCategory(template.category)}
            </span>
          </div>
          <p className="font-sans text-xs text-ink-muted">
            {paused
              ? `${formatFrequency(template.frequency)} · Paused`
              : `${formatFrequency(template.frequency)} · Next: ${formatNextRunAt(template.nextRunAt)}`}
          </p>
        </div>
        <div className="flex flex-col items-end gap-2">
          <Money amount={template.amount} />
          {canDeactivate && !paused && (
            <button
              type="button"
              onClick={handleDeactivate}
              disabled={deactivating}
              className="rounded-full border border-negative px-3 py-1 font-sans text-xs font-semibold text-negative transition-colors hover:bg-negative hover:text-on-negative focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-negative disabled:cursor-not-allowed disabled:opacity-60"
            >
              {deactivating ? "…" : "Cancel"}
            </button>
          )}
        </div>
      </div>
      {paused ? (
        <p role="status" className="mt-3 rounded-xl bg-negative/10 px-3 py-2 font-sans text-xs text-negative">
          {template.deactivatedReason}. Fix the cause (for example, a member who left) and set it up again.
        </p>
      ) : (
        template.consecutiveFailures > 0 &&
        template.lastFailureReason && (
          <p role="status" className="mt-3 rounded-xl bg-negative/10 px-3 py-2 font-sans text-xs text-negative">
            The last {template.consecutiveFailures === 1 ? "run" : `${template.consecutiveFailures} runs`} failed:{" "}
            {template.lastFailureReason}. It will retry, and pause if it keeps failing.
          </p>
        )
      )}
      {error && <ErrorBanner className="mt-2" message={error} />}
    </Card>
  );
}

export default function RecurringExpensesList({
  groupId,
  templates,
  currentUserId,
  onDeactivated,
}: RecurringExpensesListProps) {
  // Cancelled templates stay hidden; ones the scheduler paused are shown so people learn why
  // the expense stopped appearing.
  const active = templates.filter((t) => t.active || t.deactivatedReason);

  if (active.length === 0) {
    return (
      <EmptyState
        title="No recurring expenses yet"
        hint="Set up rent, subscriptions, or anything else that repeats."
      />
    );
  }

  return (
    <ul className="space-y-3">
      {active.map((template) => (
        <li key={template.id}>
          <RecurringExpenseItem
            groupId={groupId}
            template={template}
            canDeactivate={template.createdByUserId === currentUserId}
            onDeactivated={onDeactivated}
          />
        </li>
      ))}
    </ul>
  );
}
