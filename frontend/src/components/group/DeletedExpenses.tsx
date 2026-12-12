"use client";

import { useEffect, useState } from "react";
import Button from "@/components/Button";
import ErrorBanner from "@/components/ErrorBanner";
import Money from "@/components/Money";
import { DeletedExpense, ExpenseResponse, listDeletedExpenses, restoreExpense } from "@/lib/expenses";

interface DeletedExpensesProps {
  groupId: string;
  currentUserId: string;
  // Bumped whenever something is deleted or restored, so the list stays current.
  refreshKey: number;
  onRestored: (expense: ExpenseResponse) => void;
}

// Expenses that were deleted but can still be brought back, by the person who paid.
export default function DeletedExpenses({ groupId, currentUserId, refreshKey, onRestored }: DeletedExpensesProps) {
  const [open, setOpen] = useState(false);
  const [items, setItems] = useState<DeletedExpense[] | null>(null);
  const [restoringId, setRestoringId] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    listDeletedExpenses(groupId)
      .then(setItems)
      .catch(() => setItems(null));
  }, [groupId, refreshKey]);

  async function handleRestore(item: DeletedExpense) {
    setError(null);
    setRestoringId(item.expense.id);
    try {
      const restored = await restoreExpense(groupId, item.expense.id);
      setItems((prev) => (prev ? prev.filter((i) => i.expense.id !== item.expense.id) : prev));
      onRestored(restored);
    } catch (err) {
      setError(err instanceof Error ? err.message : "Failed to restore the expense");
    } finally {
      setRestoringId(null);
    }
  }

  if (!items || items.length === 0) return null;

  return (
    <div className="mt-6">
      <button
        type="button"
        onClick={() => setOpen((o) => !o)}
        aria-expanded={open}
        className="touch-target rounded-full font-sans text-sm font-semibold text-ink-muted transition-colors hover:text-ink focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-primary"
      >
        {open ? "Hide" : "Show"} recently deleted ({items.length})
      </button>

      {open && (
        <div className="mt-3">
          {error && <ErrorBanner className="mb-3" message={error} />}
          <ul className="space-y-2">
            {items.map((item) => (
              <li
                key={item.expense.id}
                className="flex items-center justify-between gap-3 rounded-2xl border border-border bg-surface px-4 py-3"
              >
                <div className="min-w-0">
                  <p className="truncate font-sans text-sm font-semibold text-ink">{item.expense.description}</p>
                  <p className="font-sans text-xs text-ink-muted">
                    Deleted by {item.deletedByName} · {new Date(item.deletedAt).toLocaleDateString()}
                  </p>
                </div>
                <div className="flex shrink-0 items-center gap-3">
                  <Money amount={item.expense.amount} />
                  {item.expense.paidByUserId === currentUserId && (
                    <Button
                      variant="secondary"
                      loading={restoringId === item.expense.id}
                      loadingLabel="Restoring…"
                      disabled={restoringId !== null}
                      onClick={() => handleRestore(item)}
                    >
                      Restore
                    </Button>
                  )}
                </div>
              </li>
            ))}
          </ul>
          <p className="mt-2 font-sans text-xs text-ink-muted">
            Only the person who paid can restore an expense. Deleted expenses aren’t counted in balances.
          </p>
        </div>
      )}
    </div>
  );
}
