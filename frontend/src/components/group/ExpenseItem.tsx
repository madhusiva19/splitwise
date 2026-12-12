"use client";

import { useState } from "react";
import Card from "@/components/Card";
import Money from "@/components/Money";
import ExpenseConfirmation from "@/components/group/ExpenseConfirmation";
import ExpenseHistory from "@/components/group/ExpenseHistory";
import ReceiptSection from "@/components/group/ReceiptSection";
import { ExpenseResponse, formatCategory } from "@/lib/expenses";
import { formatDay } from "@/lib/format";

interface ExpenseItemProps {
  groupId: string;
  expense: ExpenseResponse;
  currentUserId: string;
  onResponded: (expense: ExpenseResponse) => void;
  canManage: boolean;
  onEdit: () => void;
  onDelete: () => void;
  deleting: boolean;
  onReceiptChanged: (hasReceipt: boolean) => void;
}

export default function ExpenseItem({
  groupId,
  expense,
  currentUserId,
  onResponded,
  canManage,
  onEdit,
  onDelete,
  deleting,
  onReceiptChanged,
}: ExpenseItemProps) {
  const [expanded, setExpanded] = useState(false);
  const [showHistory, setShowHistory] = useState(false);

  // The payer's own share is never in question, so only the others' answers count.
  const others = expense.shares.filter((s) => s.userId !== expense.paidByUserId);
  const disputedCount = others.filter((s) => s.status === "DISPUTED").length;
  const allConfirmed = others.length > 0 && others.every((s) => s.status === "CONFIRMED");
  const myShare =
    expense.paidByUserId !== currentUserId ? expense.shares.find((s) => s.userId === currentUserId) : undefined;
  const needsMyAnswer = myShare?.status === "PENDING";

  return (
    <Card className="transition-shadow hover:shadow-lg">
      <button
        type="button"
        onClick={() => setExpanded((e) => !e)}
        aria-expanded={expanded}
        className="-m-2 flex w-full items-center justify-between gap-3 rounded-xl p-2 text-left transition-colors hover:bg-surface-muted focus-visible:outline focus-visible:outline-2 focus-visible:-outline-offset-2 focus-visible:outline-primary"
      >
        <svg
          viewBox="0 0 24 24"
          fill="none"
          stroke="currentColor"
          strokeWidth={2}
          strokeLinecap="round"
          strokeLinejoin="round"
          className={`h-3.5 w-3.5 shrink-0 text-ink-muted transition-transform ${expanded ? "rotate-90" : ""}`}
          aria-hidden="true"
        >
          <path d="M9 18l6-6-6-6" />
        </svg>
        <div className="min-w-0 flex-1">
          <div className="flex flex-wrap items-center gap-2">
            <p className="truncate font-sans text-base font-semibold text-ink">{expense.description}</p>
            <span className="shrink-0 rounded-full bg-surface-muted px-2.5 py-0.5 font-sans text-xs text-ink-muted">
              {formatCategory(expense.category)}
            </span>
            {disputedCount > 0 ? (
              <span className="shrink-0 rounded-full bg-negative/15 px-2.5 py-0.5 font-sans text-xs font-semibold text-negative">
                Disputed
              </span>
            ) : needsMyAnswer ? (
              <span className="shrink-0 rounded-full bg-accent-soft px-2.5 py-0.5 font-sans text-xs font-semibold text-ink">
                Needs your OK
              </span>
            ) : allConfirmed ? (
              <span className="shrink-0 rounded-full bg-positive/15 px-2.5 py-0.5 font-sans text-xs font-semibold text-positive">
                Confirmed
              </span>
            ) : null}
            {expense.hasReceipt && (
              <svg
                viewBox="0 0 24 24"
                fill="none"
                stroke="currentColor"
                strokeWidth={2}
                strokeLinecap="round"
                strokeLinejoin="round"
                className="h-3.5 w-3.5 shrink-0 text-ink-muted"
                aria-label="Has a receipt"
              >
                <title>Has a receipt</title>
                <path d="M21.44 11.05l-9.19 9.19a6 6 0 0 1-8.49-8.49l9.19-9.19a4 4 0 0 1 5.66 5.66l-9.2 9.19a2 2 0 0 1-2.83-2.83l8.49-8.48" />
              </svg>
            )}
          </div>
          <p className="truncate font-sans text-xs text-ink-muted">
            Paid by {expense.paidByName} · {formatDay(expense.createdAt)}
          </p>
        </div>
        <Money amount={expense.amount} />
      </button>

      {expanded && (
        <div className="mt-3 border-t border-border pt-3">
          <ul className="space-y-1.5">
            {expense.shares.map((share) => (
              <li key={share.userId} className="font-sans text-sm text-ink">
                <div className="flex items-center justify-between gap-3">
                  <span className="flex min-w-0 items-center gap-2">
                    <span className="truncate">{share.userName}</span>
                    {share.userId !== expense.paidByUserId && (
                      <span
                        className={`shrink-0 text-xs ${
                          share.status === "CONFIRMED"
                            ? "text-positive"
                            : share.status === "DISPUTED"
                              ? "font-semibold text-negative"
                              : "text-ink-muted"
                        }`}
                      >
                        {share.status === "CONFIRMED" ? "✓ Confirmed" : share.status === "DISPUTED" ? "Disputed" : "Not yet"}
                      </span>
                    )}
                  </span>
                  <Money amount={share.shareAmount} />
                </div>
                {share.status === "DISPUTED" && share.disputeReason && (
                  <p className="mt-0.5 font-sans text-xs text-negative">“{share.disputeReason}”</p>
                )}
              </li>
            ))}
          </ul>

          {disputedCount > 0 && (
            <p className="mt-3 font-sans text-xs text-ink-muted">
              Disputed shares aren’t counted in balances.{" "}
              {canManage
                ? "Edit or delete this expense to resolve it."
                : `${expense.paidByName} can edit or delete it to resolve this.`}
            </p>
          )}

          {myShare && (
            <ExpenseConfirmation groupId={groupId} expense={expense} share={myShare} onResponded={onResponded} />
          )}

          {canManage && (
            <div className="mt-3 flex gap-4">
              <button
                type="button"
                onClick={onEdit}
                aria-label={`Edit "${expense.description}"`}
                className="touch-target rounded-full font-sans text-sm font-semibold text-primary transition-colors hover:opacity-80 focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-primary"
              >
                Edit
              </button>
              <button
                type="button"
                onClick={onDelete}
                disabled={deleting}
                aria-label={`Delete "${expense.description}"`}
                className="touch-target rounded-full font-sans text-sm font-semibold text-negative transition-colors hover:opacity-80 focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-negative disabled:cursor-not-allowed disabled:opacity-60"
              >
                {deleting ? "Deleting…" : "Delete"}
              </button>
            </div>
          )}

          <div className="mt-3">
            <button
              type="button"
              onClick={() => setShowHistory((h) => !h)}
              aria-expanded={showHistory}
              className="rounded-full font-sans text-xs font-semibold text-ink-muted transition-colors hover:text-ink focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-primary"
            >
              {showHistory ? "Hide history" : "Show history"}
            </button>
            {showHistory && (
              <ExpenseHistory
                groupId={groupId}
                expenseId={expense.id}
                version={`${expense.description}|${expense.amount}|${expense.shares.length}`}
              />
            )}
          </div>

          <ReceiptSection
            groupId={groupId}
            expenseId={expense.id}
            hasReceipt={expense.hasReceipt}
            onChanged={onReceiptChanged}
          />
        </div>
      )}
    </Card>
  );
}
