"use client";

import { useEffect, useMemo, useState } from "react";
import Card from "@/components/Card";
import ErrorBanner from "@/components/ErrorBanner";
import EmptyState from "@/components/EmptyState";
import { CardListSkeleton } from "@/components/Skeleton";
import AddExpenseForm from "@/components/AddExpenseForm";
import CategoryBreakdownChart from "@/components/CategoryBreakdownChart";
import SpendingTrendInsights from "@/components/SpendingTrendInsights";
import ExpenseItem from "@/components/group/ExpenseItem";
import LiveBillsSection from "@/components/group/LiveBillsSection";
import DeletedExpenses from "@/components/group/DeletedExpenses";
import { useCurrency } from "@/lib/currency";
import { GroupMember } from "@/lib/groups";
import {
  deleteExpense,
  restoreExpense,
  formatCategory,
  ExpenseResponse,
  ExpenseCategory,
  CategoryBreakdown,
  SpendingTrendResponse,
} from "@/lib/expenses";
import { formatAmount } from "@/lib/format";

interface ExpensesTabProps {
  groupId: string;
  members: GroupMember[];
  expenses: ExpenseResponse[] | null;
  categoryBreakdown: CategoryBreakdown[] | null;
  spendingTrend: SpendingTrendResponse | null;
  currentUserId: string;
  /** Set by "Add as expense" on the shopping list: opens the form with this description. */
  draftDescription?: string | null;
  onDraftUsed?: () => void;
  onExpensesChanged: (expenses: ExpenseResponse[]) => void;
  onDerivedDataChanged: () => Promise<void>;
}

export default function ExpensesTab({
  groupId,
  members,
  expenses,
  categoryBreakdown,
  spendingTrend,
  currentUserId,
  draftDescription,
  onDraftUsed,
  onExpensesChanged,
  onDerivedDataChanged,
}: ExpensesTabProps) {
  const { symbol } = useCurrency();
  const [showExpenseForm, setShowExpenseForm] = useState(false);

  // Arriving from the shopping list with something to record: open the form for it.
  // The text is copied here and the parent told, so coming back to this tab later doesn't reopen it.
  const [prefill, setPrefill] = useState<string | null>(null);
  useEffect(() => {
    if (draftDescription) {
      setPrefill(draftDescription);
      setEditingExpense(null);
      setShowExpenseForm(true);
      onDraftUsed?.();
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [draftDescription]);
  const [editingExpense, setEditingExpense] = useState<ExpenseResponse | null>(null);
  const [deletingExpenseId, setDeletingExpenseId] = useState<string | null>(null);
  const [expenseActionError, setExpenseActionError] = useState<string | null>(null);
  const [expenseSearch, setExpenseSearch] = useState("");
  const [categoryFilter, setCategoryFilter] = useState<ExpenseCategory | null>(null);
  const [visibleExpenseCount, setVisibleExpenseCount] = useState(10);
  const [deletedRefreshKey, setDeletedRefreshKey] = useState(0);
  const [justDeleted, setJustDeleted] = useState<ExpenseResponse | null>(null);
  const [undoing, setUndoing] = useState(false);

  async function handleExpenseSaved(expense: ExpenseResponse) {
    setPrefill(null);
    setShowExpenseForm(false);
    setEditingExpense(null);

    // Fetch the derived views before touching state, so the expense list and the
    // balances/settlements/category chart update together in one render instead of
    // the list changing first and the chart briefly showing stale data.
    await onDerivedDataChanged();
    if (!expenses) {
      onExpensesChanged([expense]);
      return;
    }
    const exists = expenses.some((e) => e.id === expense.id);
    onExpensesChanged(exists ? expenses.map((e) => (e.id === expense.id ? expense : e)) : [expense, ...expenses]);
  }

  // A confirmation or dispute changes the balances, so refresh those along with the expense.
  async function handleExpenseResponded(updated: ExpenseResponse) {
    await onDerivedDataChanged();
    if (expenses) onExpensesChanged(expenses.map((e) => (e.id === updated.id ? updated : e)));
  }

  async function handleDeleteExpense(expense: ExpenseResponse) {
    if (!window.confirm(`Delete "${expense.description}"? You can restore it afterwards.`)) return;
    setExpenseActionError(null);
    setDeletingExpenseId(expense.id);

    try {
      await deleteExpense(groupId, expense.id);
      await onDerivedDataChanged();
      if (expenses) onExpensesChanged(expenses.filter((e) => e.id !== expense.id));
      setJustDeleted(expense);
      setDeletedRefreshKey((k) => k + 1);
    } catch (err) {
      setExpenseActionError(err instanceof Error ? err.message : "Failed to delete expense");
    } finally {
      setDeletingExpenseId(null);
    }
  }

  // Shared by the "Undo" banner and the recently-deleted list: put the expense back everywhere.
  async function handleRestored(restored: ExpenseResponse) {
    setJustDeleted(null);
    setDeletedRefreshKey((k) => k + 1);
    await onDerivedDataChanged();
    onExpensesChanged([restored, ...(expenses ?? []).filter((e) => e.id !== restored.id)]);
  }

  async function handleUndoDelete() {
    if (!justDeleted) return;
    setExpenseActionError(null);
    setUndoing(true);
    try {
      await handleRestored(await restoreExpense(groupId, justDeleted.id));
    } catch (err) {
      setExpenseActionError(err instanceof Error ? err.message : "Failed to restore the expense");
    } finally {
      setUndoing(false);
    }
  }

  function handleCategoryChartClick(category: ExpenseCategory) {
    setCategoryFilter((prev) => (prev === category ? null : category));
    setVisibleExpenseCount(10);
  }

  const filteredExpenses = useMemo(() => {
    if (!expenses) return null;
    const query = expenseSearch.trim().toLowerCase();
    return expenses.filter((e) => {
      const matchesQuery = query.length === 0 || e.description.toLowerCase().includes(query);
      const matchesCategory = categoryFilter === null || e.category === categoryFilter;
      return matchesQuery && matchesCategory;
    });
  }, [expenses, expenseSearch, categoryFilter]);

  const expensesFiltered = expenseSearch.trim().length > 0 || categoryFilter !== null;

  return (
    <div>
      <LiveBillsSection groupId={groupId} />

      <div className="mb-4 flex items-center justify-between gap-3">
        {expenses !== null && expenses.length > 0 && (
          <p className="font-sans text-sm text-ink-muted">
            {expensesFiltered && filteredExpenses
              ? `${filteredExpenses.length} of ${expenses.length} expenses`
              : `${expenses.length} ${expenses.length === 1 ? "expense" : "expenses"}`}{" "}
            · Total{" "}
            <span className="font-semibold text-ink">
              {symbol}{formatAmount((filteredExpenses ?? expenses).reduce((sum, e) => sum + e.amount, 0))}
            </span>
          </p>
        )}
        <button
          type="button"
          onClick={() => {
            setEditingExpense(null);
            setShowExpenseForm((s) => !s);
          }}
          className="ml-auto touch-target rounded-full font-sans text-sm font-semibold text-primary transition-colors hover:opacity-80 focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-primary"
        >
          {showExpenseForm ? "Cancel" : "+ Add expense"}
        </button>
      </div>

      {showExpenseForm && (
        <Card className="mb-6">
          <AddExpenseForm
            key={prefill ?? "new"}
            groupId={groupId}
            members={members}
            initialDescription={prefill ?? undefined}
            onSaved={handleExpenseSaved}
            onCancel={() => {
              setShowExpenseForm(false);
              setPrefill(null);
            }}
          />
        </Card>
      )}

      {editingExpense && (
        <Card className="mb-6">
          <AddExpenseForm
            groupId={groupId}
            members={members}
            expense={editingExpense}
            onSaved={handleExpenseSaved}
            onCancel={() => setEditingExpense(null)}
          />
        </Card>
      )}

      <CategoryBreakdownChart
        breakdown={categoryBreakdown}
        activeCategory={categoryFilter}
        onCategoryClick={handleCategoryChartClick}
      />

      <SpendingTrendInsights trend={spendingTrend} />

      {expenseActionError && <ErrorBanner className="mb-4" message={expenseActionError} />}

      {justDeleted && (
        <div
          role="status"
          className="mb-4 flex items-center justify-between gap-3 rounded-xl bg-surface-muted px-3.5 py-2.5 font-sans text-sm text-ink"
        >
          <span className="min-w-0 truncate">Deleted “{justDeleted.description}”.</span>
          <span className="flex shrink-0 items-center gap-3">
            <button
              type="button"
              onClick={handleUndoDelete}
              disabled={undoing}
              className="rounded-full font-semibold text-primary transition-colors hover:opacity-80 focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-primary disabled:opacity-60"
            >
              {undoing ? "Restoring…" : "Undo"}
            </button>
            <button
              type="button"
              onClick={() => setJustDeleted(null)}
              aria-label="Dismiss"
              className="rounded-full text-ink-muted transition-colors hover:text-ink focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-primary"
            >
              ✕
            </button>
          </span>
        </div>
      )}

      {expenses !== null && expenses.length > 0 && (
        <div className="mb-4 flex flex-wrap items-center gap-2">
          <input
            type="search"
            value={expenseSearch}
            onChange={(e) => {
              setExpenseSearch(e.target.value);
              setVisibleExpenseCount(10);
            }}
            aria-label="Search expenses"
            placeholder="Search expenses…"
            className="min-w-0 flex-1 rounded-xl border border-transparent bg-surface-muted px-4 py-2 font-sans text-sm text-ink outline-none transition-colors focus:border-primary focus:ring-2 focus:ring-primary/20"
          />
          {categoryFilter && (
            <button
              type="button"
              onClick={() => handleCategoryChartClick(categoryFilter)}
              className="flex items-center gap-1.5 rounded-full bg-primary-soft px-3 py-1.5 font-sans text-xs font-semibold text-primary transition-colors hover:opacity-80 focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-primary"
            >
              {formatCategory(categoryFilter)}
              <span aria-hidden="true">×</span>
            </button>
          )}
        </div>
      )}

      {expenses === null ? (
        <CardListSkeleton count={3} />
      ) : expenses.length === 0 ? (
        <EmptyState
          title="No expenses yet"
          hint="Add the first expense to start tracking who paid for what."
        />
      ) : filteredExpenses && filteredExpenses.length === 0 ? (
        <EmptyState
          title="No expenses match"
          hint="Try a different search term or clear the category filter."
        />
      ) : (
        <>
          <ul className="space-y-3">
            {filteredExpenses!.slice(0, visibleExpenseCount).map((expense) => (
              <li key={expense.id}>
                <ExpenseItem
                  groupId={groupId}
                  expense={expense}
                  currentUserId={currentUserId}
                  onResponded={handleExpenseResponded}
                  canManage={expense.paidByUserId === currentUserId}
                  onEdit={() => {
                    setShowExpenseForm(false);
                    setEditingExpense(expense);
                  }}
                  onDelete={() => handleDeleteExpense(expense)}
                  deleting={deletingExpenseId === expense.id}
                  onReceiptChanged={(hasReceipt) =>
                    onExpensesChanged(
                      (expenses ?? []).map((e) => (e.id === expense.id ? { ...e, hasReceipt } : e))
                    )
                  }
                />
              </li>
            ))}
          </ul>
          {filteredExpenses!.length > visibleExpenseCount && (
            <div className="mt-4 flex justify-center">
              <button
                type="button"
                onClick={() => setVisibleExpenseCount((c) => c + 10)}
                className="rounded-full border border-border px-4 py-2 font-sans text-sm font-semibold text-ink-muted transition-colors hover:text-ink focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-primary"
              >
                Show more ({filteredExpenses!.length - visibleExpenseCount} more)
              </button>
            </div>
          )}
        </>
      )}

      <DeletedExpenses
        groupId={groupId}
        currentUserId={currentUserId}
        refreshKey={deletedRefreshKey}
        onRestored={handleRestored}
      />
    </div>
  );
}
